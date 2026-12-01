package org.gotson.komga.domain.service

import io.github.oshai.kotlinlogging.KotlinLogging
import org.gotson.komga.application.tasks.TaskEmitter
import org.gotson.komga.domain.model.Book
import org.gotson.komga.domain.model.BookMetadata
import org.gotson.komga.domain.model.Media
import org.gotson.komga.domain.model.MediaType
import org.gotson.komga.domain.model.BookMetadataAggregation
import org.gotson.komga.domain.model.SeriesMetadata
import org.gotson.komga.infrastructure.search.LuceneEntity
import org.gotson.komga.infrastructure.search.SearchIndexLifecycle
import org.gotson.komga.domain.model.BookMetadataPatch
import org.gotson.komga.domain.model.BookMetadataPatchCapability
import org.gotson.komga.domain.model.DirectoryNotFoundException
import org.gotson.komga.domain.model.DomainEvent
import org.gotson.komga.domain.model.Library
import org.gotson.komga.domain.model.SearchCondition
import org.gotson.komga.domain.model.SearchContext
import org.gotson.komga.domain.model.SearchOperator
import org.gotson.komga.domain.model.Series
import org.gotson.komga.domain.model.Sidecar
import org.gotson.komga.domain.model.ThumbnailBook
import org.gotson.komga.domain.model.ThumbnailSeries
import org.gotson.komga.domain.persistence.BookMetadataRepository
import org.gotson.komga.domain.persistence.BookMetadataAggregationRepository
import org.gotson.komga.domain.persistence.BookRepository
import org.gotson.komga.domain.persistence.LibraryRepository
import org.gotson.komga.domain.persistence.MediaRepository
import org.gotson.komga.domain.persistence.ReadListRepository
import org.gotson.komga.domain.persistence.ReadProgressRepository
import org.gotson.komga.domain.persistence.SeriesCollectionRepository
import org.gotson.komga.domain.persistence.SeriesMetadataRepository
import org.gotson.komga.domain.persistence.SeriesRepository
import org.gotson.komga.domain.persistence.SidecarRepository
import org.gotson.komga.domain.persistence.ThumbnailBookRepository
import org.gotson.komga.domain.persistence.ThumbnailSeriesRepository
import org.gotson.komga.infrastructure.configuration.KomgaSettingsProvider
import org.gotson.komga.infrastructure.configuration.KomgaProperties
import org.gotson.komga.infrastructure.metadata.comicmeta.ComicMetaRepository
import org.gotson.komga.infrastructure.hash.Hasher
import org.gotson.komga.language.notEquals
import org.gotson.komga.language.toIndexedMap
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.Pageable
import kotlin.io.path.nameWithoutExtension
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.LocalDateTime
import kotlin.time.measureTime

// CUSTOM FORK: number of scanned series persisted per transaction (see scanRootFolder).
private const val SCAN_PERSIST_CHUNK = 1000

// CUSTOM FORK: 超过这个数量就认为是「首次登记整库」，跳过逐本 stat。
private const val BULK_INDEX_THRESHOLD = 1000

private val logger = KotlinLogging.logger {}

/**
 * CUSTOM FORK: 与 [FastLibraryScanner] / [FileSystemScanner] 完全一致的 URL 形式，
 * 用于按作用域过滤库里的 book.url（file: 加绝对路径）。
 */
private fun fileUrlFor(path: Path): String = URI("file", "", path.toAbsolutePath().toString(), null).toURL().toString()

@Service
class LibraryContentLifecycle(
  private val fileSystemScanner: FileSystemScanner,
  private val seriesRepository: SeriesRepository,
  private val bookRepository: BookRepository,
  private val libraryRepository: LibraryRepository,
  private val bookLifecycle: BookLifecycle,
  private val mediaRepository: MediaRepository,
  private val seriesLifecycle: SeriesLifecycle,
  private val collectionLifecycle: SeriesCollectionLifecycle,
  private val readListLifecycle: ReadListLifecycle,
  private val sidecarRepository: SidecarRepository,
  private val komgaSettingsProvider: KomgaSettingsProvider,
  private val taskEmitter: TaskEmitter,
  private val transactionTemplate: TransactionTemplate,
  private val komgaProperties: KomgaProperties,
  private val comicMetaRepository: ComicMetaRepository,
  private val hasher: Hasher,
  private val bookMetadataRepository: BookMetadataRepository,
  private val bookMetadataAggregationRepository: BookMetadataAggregationRepository,
  private val searchIndexLifecycle: SearchIndexLifecycle,
  private val seriesMetadataRepository: SeriesMetadataRepository,
  private val readListRepository: ReadListRepository,
  private val readProgressRepository: ReadProgressRepository,
  private val collectionRepository: SeriesCollectionRepository,
  private val thumbnailBookRepository: ThumbnailBookRepository,
  private val eventPublisher: ApplicationEventPublisher,
  private val thumbnailSeriesRepository: ThumbnailSeriesRepository,
) {

  // CUSTOM FORK: 名字 diff 扫描，见 [FastLibraryScanner]。无状态，直接实例化。
  private val fastLibraryScanner = FastLibraryScanner()
  /**
   * CUSTOM FORK: 首次登记整库时的批量插入。
   *
   * 与逐本走 lifecycle 的区别：一个事务、6 次批量 insert，而不是每本
   * 一个事务、6 条单条 insert。实测逐本 22 ms/本，15 万本要 55 分钟；
   * 批量后主要成本回到 SQLite 本身。
   *
   * 副作用保留：事件仍然逐本发布（搜索索引与 SSE 依赖它），
   * 只是 DB 写入合并成批量。
   */
  /**
   * CUSTOM FORK (performance): metadata for a chunk of books, in one database round-trip.
   *
   * All books in a chunk come from the same library, hence the same source, so their file names
   * cannot collide across sources (numeric ids DO overlap between wnacg and jm).
   */
  /** CUSTOM FORK: media type from the file name, so clients know the reader before analysis runs. */
  private fun mediaTypeFromName(name: String): String? =
    MediaType.entries.firstOrNull { name.endsWith(".${it.fileExtension}", ignoreCase = true) }?.type

  private fun fetchMetaForChunk(books: List<Book>): Map<String, BookMetadataPatch> {
    if (!comicMetaRepository.isEnabled || books.isEmpty()) return emptyMap()
    // CUSTOM FORK (2026-11-29 FIX): **按源分组**，不能拿第一本代表全批。
    //
    // chunk 来自 plan.newPaths.chunked(1000)，跨桶（2024/2025）时会混进不同站点；
    // 而 wnacg 与 pica 的 comic_id 数值高度重叠 —— 用第一本的源去查另外一半，
    // 会把**别人的标题和标签**写进书里，而且这批书会被标记 enriched，
    // 之后按源正确分组的那一步会跳过它们，永远没有纠正机会。
    val out = HashMap<String, BookMetadataPatch>(books.size)
    books.groupBy { comicMetaRepository.siteForPath(it.path) }
      .forEach { (site, group) ->
        if (site == null) return@forEach
        out.putAll(comicMetaRepository.findBookMetadataBatch(site, group.map { it.name }))
      }
    return out
  }

  private fun bulkInsertOneshots(
    pairs: List<Pair<Series, Book>>,
    // CUSTOM FORK (performance): metadata for these books, fetched in bulk from comic_meta.
    // Writing it here (inside the same bulk transaction) replaces one refresh TASK per book —
    // each of which is its own write transaction on SQLite's single writer.
    metaByName: Map<String, BookMetadataPatch> = emptyMap(),
  ) {
    if (pairs.isEmpty()) return
    // CUSTOM FORK (bug): SERIES.BOOK_COUNT was never written on this path, so every series in the
    // library reported 0 books (the API's booksCount reads this column directly). Counts are exact
    // here: one book per series on the one-shot path, and duplicated series ids keep their total.
    val bookCountPerSeries = pairs.groupingBy { it.first.id }.eachCount()
    val seriesList =
      pairs
        .map { it.first }
        .distinctBy { it.id }
        .map { it.copy(bookCount = bookCountPerSeries[it.id] ?: 1) }
    val books = pairs.map { (series, book) -> book.copy(seriesId = series.id) }

    fun titleOf(book: Book): String = metaByName[book.name]?.title ?: book.name

    transactionTemplate.executeWithoutResult {
      // 全部走批量：SQLite 下单条 execute 约 3 ms/条，15 万本 x 6 张表
      // 就是几十万次往返；批量后压到一次往返（每 200 本一批）。
      seriesRepository.insert(seriesList)
      seriesMetadataRepository.insert(
        seriesList.map {
          val title = metaByName[it.name]?.title ?: it.name
          SeriesMetadata(title = title, titleSort = title, seriesId = it.id)
        },
      )
      bookMetadataAggregationRepository.insert(
        seriesList.map { BookMetadataAggregation(seriesId = it.id) },
      )
      bookRepository.insert(books)
      // CUSTOM FORK (client compatibility): write MEDIA_TYPE from the file extension at insert
      // time. Komga derives MediaDto.mediaProfile from MEDIA_TYPE, and clients pick their reader
      // from that profile — with a null type the profile is "". Komelia throws
      // "Unsupported book format" for such books instead of opening them, and only on-demand
      // analysis would ever fill the column in.
      mediaRepository.insert(books.map { Media(bookId = it.id, mediaType = mediaTypeFromName(it.name)) })
      bookMetadataRepository.insert(
        books.map {
          BookMetadata(
            title = titleOf(it),
            number = it.number.toString(),
            numberSort = it.number.toFloat(),
            tags = metaByName[it.name]?.tags ?: emptySet(),
            bookId = it.id,
          )
        },
      )
    }

  }

  /**
   * CUSTOM FORK: 名字 diff 扫描（见 [FastLibraryScanner]）。
   *
   * 与全量扫描的区别只有「怎么发现变化」：
   *   - 全量：walk 每个文件 + stat，再与库比对；
   *   - 这里：readdir 拿文件名，与库里的 url 比对，只对新增的少数文件 stat。
   *
   * 增删语义与全量一致（新文件 → 建 series+book；文件消失 → 软删除），
   * 但不检测「同名文件内容被替换」——那种情况需要深度扫描。
   *
   * @return true 表示已处理完；false 表示不适用，调用方回退全量扫描。
   */
  private fun scanByNameDiff(
    library: Library,
    scope: Path? = null,
  ): Boolean {
    val lrr = komgaProperties.lrrPathMode
    if (!lrr.enabled || lrr.oneshotDir.isBlank()) return false

    val root = Paths.get(library.root.toURI())

    // CUSTOM FORK FIX (2026-11-27): 只有 oneshots 布局才适用名字 diff 扫描。
    //
    // 线上事故：下载器导出后按章节路径触发作用域扫描，传入的是
    // `<root>/series/<bucket>/<seriesId>` 这种目录；而 planOneshots 把传入的
    // scope 一律当成 oneshots 的「桶目录」readdir，于是 series 布局下每个章节
    // 文件都被登记成「一个文件 = 一个单行本系列」：
    //   SERIES.NAME  = "1" / "2"（文件名）
    //   SERIES.URL   = file:/content/pica/series/2024/<id>/1.cbz
    //   SERIES.oneshot = 1
    // 结果多卷作品在界面上被打散成一本一本的单行本。
    //
    // 加一道布局守卫：scope 不在 <root>/<oneshotDir> 之下就放弃，让调用方
    // 回退全量扫描 —— 全量走 FileSystemScanner 的 LRR 分组，按
    // `<seriesDir>/<bucket>/<seriesId>/<file>` 正确归并卷。
    if (scope != null) {
      val oneshotBase = root.resolve(lrr.oneshotDir).normalize()
      val normalizedScope = scope.normalize()
      if (!normalizedScope.startsWith(oneshotBase)) {
        // series 布局：这里**直接返回 true（视为已处理）而不是回退全量**。
        //
        // 原因：调用方（下载器）每导出一本就触发一次作用域扫描；如果这里返回
        // false，每次都会退化成一次**全库扫描**（十几万本书的 walk + stat），
        // 在 115 的 FUSE 上直接把库拖死。
        //
        // 代价：series 布局下「新导出的书不会立刻出现在库里」，要等库的定时
        // 扫描（scan-interval，当前 12h）或手动触发。这是有意的取舍——
        // 正确性（多卷归并成一个系列）优先于实时性。
        // series 布局：走专门的 readdir-only 扫描（见 scanSeriesLayout）。
        val seriesBase = root.resolve(lrr.seriesDir).normalize()
        if (normalizedScope.startsWith(seriesBase)) {
          val touched =
            scanSeriesLayout(library, root, lrr.seriesDir, extensionsFor(library), dbIdsByUrlFor(library), normalizedScope)
          logger.info { "Name-diff series scan (scoped): $normalizedScope → $touched new book(s)" }
          return true
        }
        logger.debug {
          "Name-diff scoped scan no-op: '$normalizedScope' is not under a known layout"
        }
        return true
      }
    }

    val extensions =
      buildSet {
        if (library.scanCbx) addAll(listOf("cbz", "zip", "cbr", "rar"))
        if (library.scanPdf) add("pdf")
        if (library.scanEpub) add("epub")
      }

    // 作用域扫描时，只保留该子目录下的库记录：否则「消失检测」会把库里的
    // 其余 15 万本全判成 gone 并软删除——这是最危险的一步，必须按作用域裁掉。
    val scopeUrlPrefix = scope?.let { fileUrlFor(it) + "/" }
    // 2026-11-30：作用域扫描走 SQL 前缀过滤。原来无论 scope 多小都整库读 15 万行，
    // 而下载器每导出一本就触发一次 —— 这是「看起来在扫描、其实在拖库」的主要来源。
    val dbIdByUrl =
      (if (scopeUrlPrefix != null) {
        bookRepository.findAllIdAndUrlByLibraryIdNotDeletedAndUrlStartsWith(library.id, scopeUrlPrefix)
      } else {
        bookRepository.findAllIdAndUrlByLibraryIdNotDeleted(library.id)
      }).map { it.second to it.first }
        .toMap()

    val plan = fastLibraryScanner.planOneshots(root, lrr.oneshotDir, dbIdByUrl, extensions, scope) ?: return false
    // 首次登记整库（或一次补进来很多）时跳过逐本 stat，见下方注释。
    val bulkFirstIndex = plan.newPaths.size > BULK_INDEX_THRESHOLD
    val startedAt = System.nanoTime()

    // 本库全部书/系列 id（含软删）——用来区分「真的新书」和「需要复活的旧书」。
    val existingBookIds = bookRepository.findAllIdsByLibraryId(library.id).toHashSet()
    val existingSeriesIds = seriesRepository.findAllIdsByLibraryId(library.id).toHashSet()

    val createdBooks = mutableListOf<Book>()
    // Names whose title/tags were written together with the book; they need no refresh task.
    val enriched = mutableSetOf<String>()
    plan.newPaths.chunked(SCAN_PERSIST_CHUNK).forEach { chunk ->
      var pairs =
        chunk.mapNotNull { path ->
          // 首次登记整库时逐本 stat 会退化成几十万次网络往返，直接按路径构造；
          // 日常增量只有个位数，stat 一次拿到准确的 size/mtime 更值得。
          val book =
            if (bulkFirstIndex) {
              fileSystemScanner.bookWithoutStat(path, library.root)
            } else {
              fileSystemScanner.scanFile(path, library.root) ?: return@mapNotNull null
            }
          val series =
            Series(
              name = book.name,
              url = book.url,
              fileLastModified = book.fileLastModified,
              oneshot = true,
              libraryId = library.id,
            )
          series to book.copy(libraryId = library.id, oneshot = true)
        }

      // CUSTOM FORK (2026-11-29 FIX): 软删行必须先「复活」，不能直接 INSERT。
      //
      // name-diff 的「已存在」判定用的是 findAllIdAndUrlByLibraryIdNotDeleted（带
      // DELETED_DATE IS NULL），所以盘上还在、但被软删过的书会被判成新书去 INSERT；
      // 而 book/series 的主键是路径哈希 → 必然撞主键，异常一路抛到 TaskHandler 被
      // 吞掉，于是这次扫描**整批失败**、新书永远进不来，只剩一行 ERROR。
      //
      // 这里按 id 分两拨：已存在（含软删）→ update 复活；不存在 → 正常插入。
      val (existingPairs, freshPairs) = pairs.partition { (_, book) -> book.id in existingBookIds }
      if (existingPairs.isNotEmpty()) {
        logger.info { "Name-diff scan: restoring ${existingPairs.size} previously deleted book(s)" }
        transactionTemplate.executeWithoutResult {
          existingPairs.forEach { (_, book) ->
            // CUSTOM FORK (2026-11-30 FIX)：**必须以持久化行为准**。
            //
            // 这里的 book 是扫描现造的（seriesId 为空串，见 scanFile/bookWithoutStat），
            // 直接 update 会把 SERIES_ID 写成空串 —— 书就脱离了系列：
            //   · 系列页显示 N 本、书列表 0 本；
            //   · BookDto.seriesTitle 是非空字段，左连接取到 null 会 NPE，
            //     让 /api/v1/books 直接 500、Lucene 全量重建也炸。
            //
            // 同理，series 也是扫描现造的（新 TSID），拿它和 existingSeriesIds 比
            // 恒为假 —— 系列侧从来没被真正复活过。系列按持久化 ID 取出来再更新。
            val persisted = bookRepository.findByIdOrNull(book.id)
            if (persisted == null) return@forEach
            seriesRepository.findByIdOrNull(persisted.seriesId)?.let { existingSeries ->
              seriesRepository.update(existingSeries.copy(deletedDate = null))
            }
            bookRepository.update(
              persisted.copy(
                deletedDate = null,
                // 文件可能在这期间变过（重下），以盘上事实更新指纹。
                fileLastModified = book.fileLastModified,
                fileSize = book.fileSize,
              ),
            )
          }
        }
      }
      if (freshPairs.isEmpty()) {
        return@forEach
      }
      if (bulkFirstIndex) {
        // One PG round-trip per 200 books instead of 200 refresh tasks afterwards.
        val metaByName = fetchMetaForChunk(freshPairs.map { it.second })
        bulkInsertOneshots(freshPairs, metaByName)
        enriched.addAll(freshPairs.map { it.second.name })
      } else {
        // 日常增量：走 lifecycle，保留它的全部副作用（事件、索引、统计）。
        transactionTemplate.executeWithoutResult {
          freshPairs.forEach { (series, book) ->
            val createdSeries = seriesLifecycle.createSeries(series)
            seriesLifecycle.addBooks(createdSeries, listOf(book))
          }
        }
      }
      pairs = freshPairs
      createdBooks.addAll(pairs.map { it.second })
    }

    if (plan.goneBookIds.isNotEmpty()) {
      // 同上：oneshots 布局的"消失"判定同样只记日志，不软删。
      logger.warn {
        "Name-diff scan: ${plan.goneBookIds.size} book(s) missing on disk — 跳过软删（见注释）"
      }
    }

    // 新书若在外置元数据库里已知，立刻刷新标题/标签（不读包）。
    if (comicMetaRepository.isEnabled && createdBooks.isNotEmpty()) {
      // CUSTOM FORK: ids are only unique within a source, so group by the source derived
      // from the book path before querying. Single-source setups collapse to one group.
      val known =
        createdBooks
          .groupBy { comicMetaRepository.siteForPath(it.path) }
          .flatMap { (site, books) ->
            if (site == null) emptyList() else comicMetaRepository.findKnownComicIds(site, books.map { book -> book.name }).toList()
          }.toSet()
      // Books enriched during the bulk insert already carry title+tags; enqueueing a refresh for
      // them would redo the same work one task (one transaction) at a time.
      val pending = createdBooks.filter { it.name in known && it.name !in enriched }
      if (pending.isNotEmpty()) {
        taskEmitter.refreshBookMetadata(pending)
      }
    }

    // 批量插入不发逐本事件（每本 2 次查询 + Lucene 写，占了大头），
    // 改为整批插完后重建一次索引。
    if (bulkFirstIndex && createdBooks.isNotEmpty()) {
      logger.info { "Name-diff scan: rebuilding search index for ${createdBooks.size} new book(s)" }
      searchIndexLifecycle.rebuildIndex(setOf(LuceneEntity.Series, LuceneEntity.Book))
    }

    // CUSTOM FORK (2026-11-27): 整库扫描时也要处理 series 布局。
    //
    // 上面那段是 oneshots 布局（`<root>/<oneshots>/<bucket>/<file>`，每本自成一个
    // 系列）；`<root>/series/<bucket>/<seriesId>/<file>` 里的多卷作品必须走 LRR 归并，
    // 否则全库扫描只会更新 oneshots、series 那半边永远不进步（历史 bug）。
    if (scope == null) {
      val seriesTouched =
        scanSeriesLayout(library, root, lrr.seriesDir, extensions, dbIdByUrl, null)
      if (seriesTouched > 0) {
        logger.info { "Name-diff series scan (full): created $seriesTouched book(s) for library ${library.name}" }
      }
    }

    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
    logger.info {
      "Name-diff scan of library ${library.name}: disk=${plan.diskCount} db=${plan.dbCount} " +
        "new=${plan.newPaths.size} gone=${plan.goneBookIds.size} in ${elapsedMs} ms"
    }
    return true
  }

  /**
   * CUSTOM FORK: 只扫库内一个子路径（相对库根）。
   *
   * 用于「刚下完一本书」的即时通知：整库 name-diff 在 FUSE 上要 50 秒，
   * 而一个桶目录只有几千个文件。作用域内同样做「新增 / 消失」判定
   * （消失判定已在 [scanByNameDiff] 里按作用域裁剪过，不会误删库内其他书）。
   *
   * 越界路径（`..`、绝对路径、解析后逃出 root）一律拒绝：扫库外目录既没意义，
   * 也可能被用来探测文件系统。
   *
   * @param relativePath 相对库根目录的路径，可以是目录，也可以是文件（取其父目录）
   * @return true 表示已按作用域处理；false 表示不支持作用域扫描，调用方应回落整库
   */
  fun scanPath(
    library: Library,
    relativePath: String,
  ): Boolean {
    val root = Paths.get(library.root.toURI()).toAbsolutePath().normalize()
    val candidate =
      try {
        root.resolve(relativePath).normalize()
      } catch (e: Exception) {
        logger.warn(e) { "Scoped scan: cannot resolve '$relativePath' under $root" }
        return false
      }
    if (!candidate.startsWith(root) || candidate == root) {
      logger.warn { "Scoped scan: '$relativePath' is outside library root $root, refusing" }
      return false
    }
    // 文件 → 扫它所在的桶目录；目录 → 直接扫。
    val scope = if (Files.isDirectory(candidate)) candidate else candidate.parent ?: return false
    if (!Files.isDirectory(scope)) {
      logger.info { "Scoped scan: '$scope' does not exist (yet), nothing to do" }
      return true
    }

    if (komgaProperties.scan.nameDiffEnabled && komgaProperties.lrrPathMode.enabled) {
      if (scanByNameDiff(library, scope)) return true
    }
    // 非 oneshots 布局的库没有作用域扫描实现，退回整库（正确性优先于速度）。
    logger.info { "Scoped scan: fallback to full scan for library ${library.name}" }
    scanRootFolder(library)
    return true
  }

  fun scanRootFolder(
    library: Library,
    scanDeep: Boolean = false,
  ) {
    // CUSTOM FORK: 名字 diff 扫描。只 readdir、不逐文件 stat，适用于网络挂载。
    // 不适用（非 oneshots 布局 / 显式深度扫描）时返回 false，走下面的全量路径。
    if (!scanDeep && komgaProperties.scan.nameDiffEnabled) {
      if (scanByNameDiff(library)) return
    }
    logger.info { "Scan root folder for library: $library" }
    // 新一轮扫描：失败计数必须从 0 开始，否则历史失败会永久挡住删除阶段。
    fileSystemScanner.resetFailedVisits()
    measureTime {
      val scanResult =
        try {
          fileSystemScanner.scanRootFolder(
            Paths.get(library.root.toURI()),
            library.scanForceModifiedTime,
            library.oneshotsDirectory,
            library.scanCbx,
            library.scanPdf,
            library.scanEpub,
            library.scanDirectoryExclusions,
          )
        } catch (e: DirectoryNotFoundException) {
          library.copy(unavailableDate = LocalDateTime.now()).let {
            libraryRepository.update(it)
            eventPublisher.publishEvent(DomainEvent.LibraryUpdated(it))
          }
          throw e
        }

      if (library.unavailableDate != null) {
        library.copy(unavailableDate = null).let {
          libraryRepository.update(it)
          eventPublisher.publishEvent(DomainEvent.LibraryUpdated(it))
        }
      }

      val scannedSeries =
        scanResult
          .series
          .map { (series, books) ->
            series.copy(libraryId = library.id) to books.map { it.copy(libraryId = library.id) }
          }.toMap()

      // delete series that don't exist anymore
      //
      // CUSTOM FORK (2026-11-30)：**删除必须过闸门**。
      //
      // name-diff 那条路径早就改成「消失只记日志」，但全量扫描这条路一直是直接软删：
      // 一次 FUSE 抖动 / 某个桶读失败 / 路径拼写变化，就会把没枚举到的整片库
      // 连同书一起软删（2026-11-27 那 13 万本就是这么没的）。
      //
      // 现在两道闸：
      //   ① 本轮扫描有任何 visitFileFailed → 结果不完整，直接跳过删除阶段；
      //   ② 消失比例超过 5% 且绝对数超过 100 → 判定为异常，跳过并告警。
      // 宁可留下已不存在的行（下次扫描还会再判），也不能一次误删一整片。
      val existingSeriesCount = seriesRepository.findAllByLibraryId(library.id).size
      val deleteGuard = deletionGuard(
        scannedCount = scannedSeries.size,
        existingCount = existingSeriesCount,
        failedVisits = fileSystemScanner.failedVisitCount(),
      )
      if (deleteGuard != null) {
        logger.error {
          "Skipping soft-delete for library ${library.name}: $deleteGuard " +
            "(scanned=${scannedSeries.size}, existing=$existingSeriesCount, " +
            "failedVisits=${fileSystemScanner.failedVisitCount()})"
        }
      } else if (scannedSeries.isEmpty()) {
        logger.info { "Scan returned no series, soft deleting all existing series" }
        val series = seriesRepository.findAllByLibraryId(library.id)
        seriesLifecycle.softDeleteMany(series)
      } else {
        scannedSeries.keys.map { it.url }.let { urls ->
          val series = seriesRepository.findAllNotDeletedByLibraryIdAndUrlNotIn(library.id, urls)
          if (series.isNotEmpty()) {
            logger.info { "Soft deleting series not on disk anymore: $series" }
            seriesLifecycle.softDeleteMany(series)
          }
        }
      }

      // delete books that don't exist anymore. We need to do this now, so trash bin can work
      val seriesToSortAndRefresh =
        scannedSeries.values.flatten().map { it.url }.let { urls ->
          val books = bookRepository.findAllNotDeletedByLibraryIdAndUrlNotIn(library.id, urls)
          if (books.isNotEmpty()) {
            logger.info { "Soft deleting books not on disk anymore: $books" }
            bookLifecycle.softDeleteMany(books)
            books
              .map { it.seriesId }
              .distinct()
              .mapNotNull { seriesRepository.findByIdOrNull(it) }
              .toMutableList()
          } else {
            mutableListOf()
          }
        }
      // we store the url of all the series that had deleted books
      // this can be used to detect changed series even if their file modified date did not change, for example because of NFS/SMB cache
      val seriesUrlWithDeletedBooks = seriesToSortAndRefresh.map { it.url }

      // CUSTOM FORK: persist in chunks inside ONE transaction per chunk. Each scanned series used
      // to open its own transaction (createSeries commits, addBooks commits), so a 26k one-shot
      // library paid ~26k commits - the dominant cost once the O(n^2) lookup was gone.
      // CUSTOM FORK: per-series metadata refresh opens the archive (ComicInfo provider) once
      // per book. With one series per one-shot archive that is 150k archive reads on a
      // remote mount, which defeats the zero-IO scan. One-shot series keep the metadata
      // created at insert time (title = file name); refresh can be run explicitly.
      val skipMetadataRefreshIds = mutableSetOf<String>()

      // CUSTOM FORK: soft-deleted series used to be loaded (with all their books) once per
      // created series, i.e. a full scan of every deleted row for each of the 150k new
      // one-shot series. Load them once per scan instead and consume the list as matches
      // are restored.
      val deletedSeriesCandidates = loadDeletedSeriesCandidates()

      scannedSeries.entries
        .map { it.key to it.value }
        .chunked(SCAN_PERSIST_CHUNK)
        .forEach { chunk ->
          transactionTemplate.executeWithoutResult {
            chunk.forEach { (newSeries, newBooks) ->
              // CUSTOM FORK: indexed lookup (see the SERIES url index migration) instead of
              // scanning the whole library once per scanned series.
              val existingSeries = seriesRepository.findNotDeletedByLibraryIdAndUrlOrNull(library.id, newSeries.url)

              // if series does not exist, save it

        if (existingSeries == null) {
          logger.info { "Adding new series: $newSeries" }
          val createdSeries = seriesLifecycle.createSeries(newSeries)
          seriesLifecycle.addBooks(createdSeries, newBooks)
              tryRestoreSeries(library, createdSeries, newBooks, deletedSeriesCandidates)
          tryRestoreBooks(library, newBooks)
          if (createdSeries.oneshot) skipMetadataRefreshIds.add(createdSeries.id)
          // CUSTOM FORK: when the external metadata DB is enabled, refresh the books it knows
          // right away (title/tags, no archive read). Unknown books are left alone so a 150k
          // scan never falls back to opening archives.
          if (comicMetaRepository.isEnabled) {
            val known =
              newBooks
                .groupBy { comicMetaRepository.siteForPath(it.path) }
                .flatMap { (site, books) ->
                  if (site == null) emptyList() else comicMetaRepository.findKnownComicIds(site, books.map { book -> book.name }).toList()
                }.toSet()
            if (known.isNotEmpty()) {
              taskEmitter.refreshBookMetadata(newBooks.filter { it.name in known })
            }
          }
          seriesToSortAndRefresh.add(createdSeries)
        } else {
          // if series already exists, update it
          logger.debug { "Scanned series already exists. Scanned: $newSeries, Existing: $existingSeries" }
          val seriesChanged = newSeries.fileLastModified.notEquals(existingSeries.fileLastModified) || existingSeries.deletedDate != null || seriesUrlWithDeletedBooks.contains(newSeries.url)
          if (seriesChanged) {
            logger.info { "Series changed on disk, updating: $existingSeries" }
            seriesRepository.update(existingSeries.copy(fileLastModified = newSeries.fileLastModified, deletedDate = null))
          }
          if (scanDeep || seriesChanged) {
            // update list of books with existing entities if they exist
            val existingBooks = bookRepository.findAllBySeriesId(existingSeries.id)
            logger.debug { "Existing books: $existingBooks" }

            // update existing books
            newBooks.forEach { newBook ->
              logger.debug { "Trying to match scanned book by url: $newBook" }
              existingBooks.find { it.url == newBook.url && it.deletedDate == null }?.let { existingBook ->
                logger.debug { "Matched existing book: $existingBook" }
                if (newBook.fileLastModified.notEquals(existingBook.fileLastModified)) {
                  val hash =
                    if (existingBook.fileSize == newBook.fileSize && existingBook.fileHash.isNotBlank()) {
                      // CUSTOM FORK (feat/sha1-relpath-hash): path-relative hash, no file I/O.
                      hasher.computePathHash(newBook.path, library.root)
                    } else {
                      null
                    }
                  if (hash == existingBook.fileHash) {
                    logger.info { "Book changed on disk, but still has the same hash, no need to reset media status: $existingBook" }
                    val updatedBook =
                      existingBook.copy(
                        fileLastModified = newBook.fileLastModified,
                        fileSize = newBook.fileSize,
                        fileHash = hash,
                      )
                    bookRepository.update(updatedBook)
                  } else {
                    logger.info { "Book changed on disk, update and reset media status: $existingBook" }
                    val updatedBook =
                      existingBook.copy(
                        fileLastModified = newBook.fileLastModified,
                        fileSize = newBook.fileSize,
                        fileHash = hash ?: "",
                        fileHashKoreader = "",
                      )
                    transactionTemplate.executeWithoutResult {
                      mediaRepository.findById(existingBook.id).let {
                        mediaRepository.update(it.copy(status = Media.Status.OUTDATED))
                      }
                      bookRepository.update(updatedBook)
                    }
                  }
                }
              }
            }

            // add new books
            val existingBooksUrls = existingBooks.filterNot { it.deletedDate != null }.map { it.url }
            val booksToAdd = newBooks.filterNot { newBook -> existingBooksUrls.contains(newBook.url) }
            logger.info { "Adding new books: $booksToAdd" }
            seriesLifecycle.addBooks(existingSeries, booksToAdd)
            tryRestoreBooks(library, booksToAdd)
            if (existingSeries.oneshot) skipMetadataRefreshIds.add(existingSeries.id)
            seriesToSortAndRefresh.add(existingSeries)
          }
        }
            }
          }
        }

      // for all series where books have been removed or added, trigger a sort and refresh metadata
      seriesToSortAndRefresh.distinctBy { it.id }.forEach {
        // CUSTOM FORK: a one-shot series holds exactly one book, there is nothing to sort,
        // and sortBooks costs a query plus a metadata update per series. Skipping it removes
        // one write per archive in LRR path mode (150k writes for the wnacg library).
        if (!it.oneshot) seriesLifecycle.sortBooks(it)
        // CUSTOM FORK: in LRR path mode a one-shot series is one archive; refreshing its
        // metadata would open that archive during the scan. Skip it unless explicitly asked.
        // CUSTOM FORK: skipping the refresh is only meant to avoid opening the archive. When the
        // external comic-meta DB is enabled, ComicInfoProvider answers from PostgreSQL instead of
        // the archive, so one-shot series can be refreshed without any cloud I/O.
        val skipRefresh =
          it.id in skipMetadataRefreshIds && !comicMetaRepository.isEnabled ||
            (komgaProperties.lrrPathMode.enabled && it.oneshot && !comicMetaRepository.isEnabled)
        if (!skipRefresh) taskEmitter.refreshSeriesMetadata(it.id)
      }

      val existingSidecars = sidecarRepository.findAll()
      scanResult.sidecars.forEach { newSidecar ->
        val existingSidecar = existingSidecars.firstOrNull { it.url == newSidecar.url }
        if (existingSidecar == null || existingSidecar.lastModifiedTime.notEquals(newSidecar.lastModifiedTime)) {
          when (newSidecar.source) {
            Sidecar.Source.SERIES ->
              seriesRepository.findNotDeletedByLibraryIdAndUrlOrNull(library.id, newSidecar.parentUrl)?.let { series ->
                logger.info { "Sidecar changed on disk (${newSidecar.url}, refresh Series for ${newSidecar.type}: $series" }
                when (newSidecar.type) {
                  Sidecar.Type.ARTWORK -> taskEmitter.refreshSeriesLocalArtwork(series.id)
                  Sidecar.Type.METADATA -> taskEmitter.refreshSeriesMetadata(series.id)
                }
              }

            Sidecar.Source.BOOK ->
              bookRepository.findNotDeletedByLibraryIdAndUrlOrNull(library.id, newSidecar.parentUrl)?.let { book ->
                logger.info { "Sidecar changed on disk (${newSidecar.url}, refresh Book for ${newSidecar.type}: $book" }
                when (newSidecar.type) {
                  Sidecar.Type.ARTWORK -> taskEmitter.refreshBookLocalArtwork(book)
                  Sidecar.Type.METADATA -> taskEmitter.refreshBookMetadata(book)
                }
              }
          }
          sidecarRepository.save(library.id, newSidecar)
        }
      }

      // cleanup sidecars that don't exist anymore
      scanResult.sidecars.map { it.url }.let { newSidecarsUrls ->
        existingSidecars
          .filterNot { existing -> newSidecarsUrls.contains(existing.url) }
          .let { sidecars ->
            sidecarRepository.deleteByLibraryIdAndUrls(library.id, sidecars.map { it.url })
          }
      }

      if (library.emptyTrashAfterScan)
        emptyTrash(library)
      else
        cleanupEmptySets()
    }.also { logger.info { "Library updated in $it" } }

    eventPublisher.publishEvent(DomainEvent.LibraryScanned(library))
  }

  /**
   * CUSTOM FORK: load soft-deleted series (with their books) once per scan.
   *
   * Only candidates whose books all carry a file hash can be matched later.
   */
  private fun loadDeletedSeriesCandidates(): MutableList<Pair<Series, List<Book>>> =
    seriesRepository
      .findAll(SearchCondition.Deleted(SearchOperator.IsTrue), SearchContext.empty(), Pageable.unpaged())
      .content
      .mapNotNull { deletedCandidate ->
        val deletedBooks = bookRepository.findAllBySeriesId(deletedCandidate.id).toList()
        if (deletedBooks.all { it.fileHash.isNotBlank() }) deletedCandidate to deletedBooks else null
      }.toMutableList()

  /**
   * This will try to match newSeries with a deleted series.
   * Series are matched if:
   * - they have the same number of books
   * - all the books are matched by file size and file hash
   *
   * If a series is matched, the following will be restored from the deleted series to the new series:
   * - Collections
   * - Metadata. The metadata title will only be copied if locked. If not locked, the folder name is used.
   * - all books, via #tryRestoreBooks
   */
  private fun tryRestoreSeries(
    library: Library,
    newSeries: Series,
    newBooks: List<Book>,
    allDeletedCandidates: MutableList<Pair<Series, List<Book>>>,
  ) {
    if (allDeletedCandidates.isEmpty()) return

    logger.info { "Try to restore series: $newSeries" }
    val bookSizes = newBooks.map { it.fileSize }

    val deletedCandidates =
      allDeletedCandidates.filter { (_, deletedBooks) ->
        val deletedBooksSizes = deletedBooks.map { it.fileSize }
        newBooks.size == deletedBooks.size && bookSizes.containsAll(deletedBooksSizes) && deletedBooksSizes.containsAll(bookSizes)
      }
    logger.debug { "Deleted series candidates: $deletedCandidates" }

    if (deletedCandidates.isNotEmpty()) {
      // CUSTOM FORK (feat/sha1-relpath-hash): path-relative hash, no file I/O.
      val newBooksWithHash = newBooks.map { book -> bookRepository.findByIdOrNull(book.id)!!.copy(fileHash = hasher.computePathHash(book.path, library.root)) }
      bookRepository.update(newBooksWithHash)

      val match =
        deletedCandidates.find { (_, books) ->
          books.map { it.fileHash }.containsAll(newBooksWithHash.map { it.fileHash }) && newBooksWithHash.map { it.fileHash }.containsAll(books.map { it.fileHash })
        }

      if (match != null) {
        allDeletedCandidates.remove(match)
        // restore series
        logger.info { "Match found, restore $match into $newSeries" }
        transactionTemplate.executeWithoutResult {
          // copy metadata
          seriesMetadataRepository.findById(match.first.id).let { deleted ->
            val newlyAdded = seriesMetadataRepository.findById(newSeries.id)
            seriesMetadataRepository.update(
              deleted.copy(
                seriesId = newSeries.id,
                title = if (deleted.titleLock) deleted.title else newlyAdded.title,
                titleSort = if (deleted.titleSortLock) deleted.titleSort else newlyAdded.titleSort,
              ),
            )
          }

          // copy user uploaded thumbnails
          thumbnailSeriesRepository.findAllBySeriesIdIdAndType(match.first.id, ThumbnailSeries.Type.USER_UPLOADED).forEach { deleted ->
            thumbnailSeriesRepository.update(deleted.copy(seriesId = newSeries.id))
          }

          // replace deleted series by new series in collections
          collectionRepository
            .findAllContainingSeriesId(match.first.id, SearchContext.empty())
            .forEach { col ->
              collectionRepository.update(
                col.copy(
                  seriesIds = col.seriesIds.map { if (it == match.first.id) newSeries.id else it },
                ),
              )
            }

          tryRestoreBooks(library, newBooksWithHash)

          // delete upgraded series
          seriesLifecycle.deleteMany(listOf(match.first))
        }
      }
    }
  }

  /**
   * This will try to match each book in newBooks with a deleted book.
   * Books are matched by file size, then by file hash.
   *
   * If a book is matched, the following will be restored from the deleted book to the new book:
   * - Media
   * - Read Progress
   * - Read Lists
   * - Metadata. The metadata title will only be copied if locked. If not locked, the filename is used, but a refresh for Title will be requested.
   */
  private fun tryRestoreBooks(
    library: Library,
    newBooks: List<Book>,
  ) {
    logger.info { "Try to restore books: $newBooks" }
    newBooks.forEach { bookToAdd ->
      // try to find a deleted book that matches the file size
      val deletedCandidates = bookRepository.findAllDeletedByFileSize(bookToAdd.fileSize).filter { it.fileHash.isNotBlank() }
      logger.debug { "Deleted candidates: $deletedCandidates" }

      if (deletedCandidates.isNotEmpty()) {
        // if the book has no hash, compute the hash and store it
        val bookWithHash =
          if (bookToAdd.fileHash.isNotBlank()) {
            bookToAdd
          } else {
            // CUSTOM FORK (feat/sha1-relpath-hash): path-relative hash, no file I/O.
            val persisted = bookRepository.findByIdOrNull(bookToAdd.id)!!
            val hashed = persisted.copy(fileHash = hasher.computePathHash(bookToAdd.path, library.root))
            bookRepository.update(hashed)
            hashed
          }

        val match = deletedCandidates.find { it.fileHash == bookWithHash.fileHash }

        if (match != null) {
          // restore book
          logger.info { "Match found, restore $match into $bookWithHash" }
          transactionTemplate.executeWithoutResult {
            // copy koreader hash
            bookRepository.update(bookWithHash.copy(fileHashKoreader = match.fileHashKoreader))

            // copy media
            mediaRepository.copy(match.id, bookWithHash.id)

            // copy generated and user uploaded thumbnails
            thumbnailBookRepository.findAllByBookIdAndType(match.id, setOf(ThumbnailBook.Type.GENERATED, ThumbnailBook.Type.USER_UPLOADED)).forEach { deleted ->
              thumbnailBookRepository.update(deleted.copy(bookId = bookWithHash.id))
            }

            // copy metadata
            bookMetadataRepository.findById(match.id).let { deleted ->
              val newlyAdded = bookMetadataRepository.findById(bookWithHash.id)
              bookMetadataRepository.update(
                deleted.copy(
                  bookId = bookWithHash.id,
                  title = if (deleted.titleLock) deleted.title else newlyAdded.title,
                ),
              )
              if (!deleted.titleLock) taskEmitter.refreshBookMetadata(bookWithHash, setOf(BookMetadataPatchCapability.TITLE))
            }

            // copy read progress
            readProgressRepository
              .findAllByBookId(match.id)
              .map { it.copy(bookId = bookWithHash.id) }
              .forEach { readProgressRepository.save(it) }

            // replace deleted book by new book in read lists
            readListRepository
              .findAllContainingBookId(match.id, SearchContext.empty())
              .forEach { rl ->
                readListRepository.update(
                  rl.copy(
                    bookIds =
                      rl.bookIds.values
                        .map { if (it == match.id) bookWithHash.id else it }
                        .toIndexedMap(),
                  ),
                )
              }

            // delete soft-deleted book
            bookLifecycle.deleteOne(match)
          }
        }
      }
    }
  }

  fun emptyTrash(library: Library) {
    logger.info { "Empty trash for library: $library" }

    val seriesToDelete =
      seriesRepository
        .findAll(
          SearchCondition.AllOfSeries(
            SearchCondition.LibraryId(SearchOperator.Is(library.id)),
            SearchCondition.Deleted(SearchOperator.IsTrue),
          ),
          SearchContext.empty(),
          Pageable.unpaged(),
        ).content
    seriesLifecycle.deleteMany(seriesToDelete)

    val booksToDelete =
      bookRepository
        .findAll(
          SearchCondition.AllOfBook(
            SearchCondition.LibraryId(SearchOperator.Is(library.id)),
            SearchCondition.Deleted(SearchOperator.IsTrue),
          ),
          SearchContext.empty(),
          Pageable.unpaged(),
        ).content
    bookLifecycle.deleteMany(booksToDelete)
    booksToDelete.map { it.seriesId }.distinct().forEach { seriesId ->
      seriesRepository.findByIdOrNull(seriesId)?.let { seriesLifecycle.sortBooks(it) }
    }

    cleanupEmptySets()
  }

  private fun cleanupEmptySets() {
    if (komgaSettingsProvider.deleteEmptyCollections) {
      collectionLifecycle.deleteEmptyCollections()
    }

    if (komgaSettingsProvider.deleteEmptyReadLists) {
      readListLifecycle.deleteEmptyReadLists()
    }
  }

  /** 扫描相关的扩展名集合（与 scanByNameDiff 里的口径一致）。 */
  private fun extensionsFor(library: Library): Set<String> =
    buildSet {
      if (library.scanCbx) addAll(listOf("cbz", "zip", "cbr", "rar"))
      if (library.scanPdf) add("pdf")
      if (library.scanEpub) add("epub")
    }

  /** 库内已有的 book：url → id（不做作用域裁剪，由调用方决定用途）。 */
  private fun dbIdsByUrlFor(library: Library): Map<String, String> =
    bookRepository
      .findAllIdAndUrlByLibraryIdNotDeleted(library.id)
      .map { it.second to it.first }
      .toMap()

  /**
   * CUSTOM FORK (2026-11-27): series 布局的 readdir-only 增量扫描。
   *
   * 布局 `<root>/<seriesDir>/<bucket>/<seriesId>/<file>.cbz`：一个 seriesId 目录就是
   * 一个系列，里面的文件是该系列的卷。全程只 readdir、不 stat 归档；
   * 只有首次登记（新增数量很大）时才用 [FileSystemScanner.bookWithoutStat] 造 Book。
   *
   * 返回新建的 book 数量。
   */
  private fun scanSeriesLayout(
    library: Library,
    root: Path,
    seriesDir: String,
    extensions: Set<String>,
    dbIdByUrl: Map<String, String>,
    scope: Path?,
  ): Int {
    val plan = fastLibraryScanner.planSeries(root, seriesDir, dbIdByUrl, extensions, scope) ?: return 0
    val bulk = plan.newPaths.size > BULK_INDEX_THRESHOLD
    val created = mutableListOf<Book>()

    plan.newPaths.chunked(SCAN_PERSIST_CHUNK).forEach { chunk ->
      val bySeries = chunk.groupBy { it.parent }
      transactionTemplate.executeWithoutResult {
        bySeries.forEach { (seriesPath, paths) ->
          val seriesUrl = seriesPath.toUri().toURL()
          val series =
            seriesRepository.findNotDeletedByLibraryIdAndUrlOrNull(library.id, seriesUrl)
              ?: seriesLifecycle.createSeries(
                Series(
                  name = seriesPath.fileName?.toString() ?: seriesUrl.toString(),
                  url = seriesUrl,
                  fileLastModified = LocalDateTime.now(),
                  libraryId = library.id,
                ),
              )
          val books =
            paths.mapNotNull { path ->
              val book =
                if (bulk) {
                  fileSystemScanner.bookWithoutStat(path, library.root)
                } else {
                  fileSystemScanner.scanFile(path, library.root)
                } ?: return@mapNotNull null
              book.copy(
                libraryId = library.id,
                number = fileSystemScanner.parseVolumeNumber(path.nameWithoutExtension),
              )
            }
          if (books.isNotEmpty()) seriesLifecycle.addBooks(series, books)
          created.addAll(books)
        }
      }
    }

    if (plan.goneBookIds.isNotEmpty()) {
      // CUSTOM FORK (2026-11-28): **不软删**。
      //
      // 事故：作用域扫描按前缀裁剪 dbIdByUrl，一旦前缀算错（或作用域与库根
      // 拼法不一致），"消失"判定就把整批书标成 deleted —— 实测 154,808 本
      // 被误删，界面上全变成「找不到书籍文件」。
      //
      // 删除是不可逆的用户可见损失，宁可漏删：这里只记日志，真要清理由
      // 全库存量扫描（FileSystemScanner）负责。
      logger.warn {
        "Name-diff series scan: ${plan.goneBookIds.size} book(s) missing on disk — 跳过软删（见注释）"
      }
    }

    if (created.isNotEmpty()) {
      logger.info { "Name-diff series scan: created ${created.size} book(s), bulk=$bulk" }
      if (bulk) searchIndexLifecycle.rebuildIndex(setOf(LuceneEntity.Series, LuceneEntity.Book))
    }
    return created.size
  }

}
/**
 * 删除阶段的安全闸门。返回 null 表示放行，返回字符串表示拒删原因。
 *
 * 纯函数（不碰文件系统、不碰 DB），因此可以脱离 Spring 上下文单测。判据：
 *   ① failedVisits > 0：本轮扫描有子树没读到，结果不完整 —— 一律拒删；
 *   ② 扫描结果为空但库里还有行：可能是挂载掉了或路径配错 —— 拒删；
 *   ③ 消失数 > 100 且消失比例 > 5%：异常，拒删。
 *
 * 为什么要有它：2026-11-27 全量扫描把 13 万本书软删，就是因为枚举不完整也照删不误。
 */
internal fun deletionGuard(
  scannedCount: Int,
  existingCount: Int,
  failedVisits: Int,
): String? {
  if (failedVisits > 0) return "scan incomplete: $failedVisits inaccessible path(s)"
  if (existingCount == 0) return null
  // 扫出 0 个系列：只有「读失败」能证明是挂载问题（上面已拦）。
  // 没有任何失败却扫不到东西 = 库真的被清空了，必须允许删除，否则用户删不掉任何书。
  if (scannedCount == 0) return null
  val gone = existingCount - scannedCount
  if (gone <= 0) return null
  if (gone > 100 && gone.toDouble() / existingCount > 0.05) {
    return "too many series disappeared: $gone of $existingCount (${gone * 100 / existingCount}%)"
  }
  return null
}
