package org.gotson.komga.interfaces.api.rest

import io.github.oshai.kotlinlogging.KotlinLogging
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.gotson.komga.download.ComicMetaWriter
import org.gotson.komga.domain.model.Book
import org.gotson.komga.domain.model.Series
import org.gotson.komga.domain.persistence.BookRepository
import org.gotson.komga.domain.persistence.LibraryRepository
import org.gotson.komga.domain.persistence.SeriesRepository
import org.gotson.komga.domain.service.FileSystemScanner
import org.gotson.komga.application.tasks.TaskEmitter
import org.gotson.komga.domain.service.SeriesLifecycle
import org.gotson.komga.infrastructure.metadata.comicmeta.ComicMetaRepository
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import kotlin.io.path.nameWithoutExtension

/**
 * CUSTOM FORK (2026-11-28): 按路径直接登记一本书，**不做任何目录遍历**。
 *
 * 为什么需要：库根在 115 的 FUSE 挂载上，一次 readdir 平均 250 ms；
 * series 布局有 5 万多个目录，走扫描要 3~4 小时。而下载器本来就知道
 * 自己刚写出哪个文件，直接告诉 Komga 就能把「新书可见」压到毫秒级。
 */
@RestController
@RequestMapping("api/v1/internal/books", produces = [MediaType.APPLICATION_JSON_VALUE])
@Tag(name = "Internal", description = "内部接口（供下载器直接登记新书）")
class RegisterBookController(
  private val libraryRepository: LibraryRepository,
  private val seriesRepository: SeriesRepository,
  private val bookRepository: BookRepository,
  private val seriesLifecycle: SeriesLifecycle,
  private val fileSystemScanner: FileSystemScanner,
  private val transactionTemplate: TransactionTemplate,
  private val comicMetaRepository: ComicMetaRepository,
  private val taskEmitter: TaskEmitter,
  private val seriesMetadataRepository: org.gotson.komga.domain.persistence.SeriesMetadataRepository,
  private val comicMetaWriter: ComicMetaWriter,
) {
  private val log = KotlinLogging.logger {}

  data class RegisterRequest(
    /** 库根之下的相对路径，如 `series/2020/<id>/1.cbz`。 */
    val relativePath: String,
    /** 可选：指定库 ID。下载器与库的路径命名空间不同（宿主路径 vs 容器路径），
     *  只有库 ID 能把两者对上；不传时按路径前缀猜测。 */
    val libraryId: String? = null,
    /** 可选：信任调用方，**跳过 stat**（2026-11-28）。
     *
     * 为什么需要：库根在 115 的 FUSE 上，stat 一个未缓存的文件要回源，
     * 单次几秒；灌 20 万本时会卡在这上面（实测 1400 条/秒掉到 0.5 条/秒）。
     * 置 true 表示「路径是对的，直接建记录」，文件存在性由打开时按需验证。 */
    val trust: Boolean = false,
  )

  data class RegisterResponse(
    val status: String,
    val seriesId: String? = null,
    val bookId: String? = null,
    val message: String? = null,
  )

  /**
   * 批量登记（2026-11-28）：一次收多条，供「从 archive_file 表灌库」使用。
   * 逻辑与单本完全一致，只是省掉 HTTP 往返。
   */
  @PostMapping("/batch")
  @ResponseStatus(HttpStatus.OK)
  @PreAuthorize("hasRole('ADMIN')")
  @Operation(summary = "Register many books in one request")
  fun registerBatch(
    @RequestBody requests: List<RegisterRequest>,
  ): List<RegisterResponse> = requests.map { register(it) }

  @PostMapping
  @ResponseStatus(HttpStatus.OK)
@PreAuthorize("hasRole('ADMIN')")
  @Operation(summary = "Register a book by path without scanning the library")
  fun register(
    @RequestBody request: RegisterRequest,
  ): RegisterResponse {
    val raw = request.relativePath.trim()
    if (raw.isEmpty() || raw.split('/').any { it == ".." }) {
      return RegisterResponse(status = "skipped", message = "非法路径")
    }

    // 接受两种写法：
    //   绝对路径 `/content/pica/series/2024/<id>/1.cbz`（下载器手里就是这种）；
    //   相对库根的路径 `series/2024/<id>/1.cbz`。
    val isAbsolute = raw.startsWith("/")
    val absolute = if (isAbsolute) Path.of(raw).normalize() else null

    // 指定了库 ID 就直接用它；否则按路径前缀猜。
    val pinned = request.libraryId?.takeIf { it.isNotBlank() }?.let { libraryRepository.findByIdOrNull(it) }
    val matched =
      (if (pinned != null) listOf(pinned) else libraryRepository.findAll())
        .mapNotNull { lib ->
          val root = Path.of(lib.root.toURI()).normalize()
          val candidate = if (absolute != null) absolute else root.resolve(raw).normalize()
          if (!candidate.startsWith(root)) null else lib to candidate
        }
        .maxByOrNull { Path.of(it.first.root.toURI()).toString().length }
        ?: return RegisterResponse(status = "skipped", message = "没有匹配的库")

    val library = matched.first
    val filePath = matched.second
    val libraryRoot = Path.of(library.root.toURI()).normalize()
    if (!filePath.startsWith(libraryRoot)) {
      return RegisterResponse(status = "skipped", message = "路径越界")
    }
    // trust 模式不做 stat：库根在 FUSE 上，未缓存的文件 stat 一次就要回源 115。
    if (!request.trust && !Files.isRegularFile(filePath)) {
      return RegisterResponse(status = "skipped", message = "文件不存在或越界")
    }

    // URL 比较不能直接用字符串：`Path.toUri()` 产出 `file:///content/...`，
    // 而 Komga 库里存的是 `file:/content/...`（它用 URI("file","",path) 构造）。
    // 字符串比较会判成「不存在」→ 再插一条 → 撞 PRIMARY KEY。
    // 这里统一按规范化后的 Path 比较。
    // 用 Komga 自己的规则算书 ID（路径哈希）来判断是否已登记。
    // 比 URL 字符串比较可靠：库里存的是 `file:/…/`，而 Path.toUri 产出 `file:///…`，
    // 且软删的书不会出现在「未删除」列表里，会退化成再插一条 → 撞主键。
    val probedBook = fileSystemScanner.bookWithoutStat(filePath, library.root)
    if (bookRepository.findByIdOrNull(probedBook.id) != null) {
      // CUSTOM FORK 2026-12-13：把 bookId 一起返回，上传器拿到才能顺手触发分析/封面
      return RegisterResponse(status = "existed", bookId = probedBook.id, message = "该书已登记")
    }


    var seriesId: String? = null
    var bookId: String? = null

    // 幂等：并发或重试时，「查不存在 → 插入」之间有竞态，会撞主键。
    // 2026-11-28 实测：下载器批量重试登记时，每分钟十几次 500 + 写锁竞争，
    // 把读请求拖到 20 秒以上。冲突不是错误——它恰好证明书已经在了。
    try {
    transactionTemplate.executeWithoutResult {
      // oneshots 布局：一个归档就是一个单行本，系列 = 该书自己（与扫描路径一致）。
      // series 布局：一个目录 = 一个系列，卷 = 目录下的文件。
      val isOneshot = filePath.toString().contains("/oneshots/")
      val seriesPath = if (isOneshot) filePath else filePath.parent
      // 与 Komga 自己的 directoryUrlFromPath 保持一致的构造方式（file:/…/），
      // 否则按 URL 查「已存在的系列」永远查不到，每登记一卷都会新开一个系列。
      val seriesUrl =
        if (isOneshot) {
          java.net.URI("file", "", filePath.toString(), null).toURL()
        } else {
          java.net.URI("file", "", seriesPath.toString() + "/", null).toURL()
        }
      // CUSTOM FORK 2026-12-14：多卷作品的系列名用元数据里的「作品标题」，
      // 否则会退化成目录名（pica 的目录名是 24 位 id）。
      val workTitle =
        if (isOneshot) {
          null
        } else {
          val site0 = comicMetaRepository.siteForPath(filePath)
          val wid = seriesPath.fileName?.toString()
          if (site0 != null && !wid.isNullOrBlank()) comicMetaRepository.findWorkTitle(site0, wid) else null
        }
      val seriesName =
        if (isOneshot) {
          filePath.nameWithoutExtension
        } else {
          workTitle ?: seriesPath.fileName?.toString() ?: seriesUrl.toString()
        }
      val series =
        seriesRepository.findNotDeletedByLibraryIdAndUrlOrNull(library.id, seriesUrl)
          ?: seriesLifecycle.createSeries(
            Series(
              name = seriesName,
              url = seriesUrl,
              fileLastModified = LocalDateTime.now(),
              libraryId = library.id,
              oneshot = isOneshot,
            ),
          )

      // 元数据（2026-11-28）：多卷作品的 comic id 是**系列目录名**，不是卷文件名。
      // 文件名是 1.cbz / 2.cbz，直接拿它去查元数据库永远查不到，界面上就只剩
      // 十六进制目录名。这里用目录名查一次，把标题与标签写到系列上。
      if (comicMetaRepository.isEnabled) {
        // CUSTOM FORK (2026-12-07)：PG 版元数据里，多卷作品的 comic_id 是**章节 id**
        // （`410044/1.cbz` → `157152`），不是目录名。用 archive_file.rel_path 还原，
        // 目录名查不到就只剩数字标题。
        val site = comicMetaRepository.siteForPath(filePath)
        val relPath = comicMetaRepository.relPathFor(filePath)
        var patch = if (site != null && relPath != null) comicMetaRepository.findBookMetadataForPath(site, relPath) else null
        // CUSTOM FORK 2026-12-13：下载器写的是 comic_meta.work(site, work_id=作品 id)，
        // 没有 archive_file.rel_path，按路径查不到 → 书名会退化成数字 id。
        // 单行本用文件名、多卷用目录名当 comicId 再查一次。
        if (patch == null && site != null) {
          val comicIdCandidate = if (isOneshot) filePath.nameWithoutExtension else seriesPath.fileName?.toString()
          if (!comicIdCandidate.isNullOrBlank()) {
            patch = comicMetaRepository.findBookMetadata(site, comicIdCandidate)
          }
        }
        if (patch != null) {
          seriesMetadataRepository.findByIdOrNull(series.id)?.let { meta ->
            seriesMetadataRepository.update(
              meta.copy(
                // CUSTOM FORK (2026-11-30)：尊重用户的锁定开关。
                // 原来直接覆盖，用户锁过的标题每导出一卷就被改写一次。
                // 多卷作品用作品标题，别用 volume.title（那是「第 N 話」）；
                // 顺手锁住，避免元数据 provider 用 volume.title 又把它覆盖回去。
                title = if (meta.titleLock) meta.title else ((if (isOneshot) patch.title else workTitle) ?: meta.title),
                titleLock = meta.titleLock || !isOneshot,
                summary = if (meta.summaryLock) meta.summary else (patch.summary ?: meta.summary),
                tags = meta.tags + (patch.tags ?: emptySet()),
              ),
            )
          }
        }
      }

      // trust 模式：不 stat、不读归档，直接按路径造 Book（大小留空，分析时再补）。
      val scanned: Book? = if (request.trust) probedBook else fileSystemScanner.scanFile(filePath, library.root)
      if (scanned != null) {
        val book =
          scanned.copy(
            libraryId = library.id,
            number = fileSystemScanner.parseVolumeNumber(filePath.nameWithoutExtension),
            // CUSTOM FORK (2026-11-30 FIX)：必须带上 oneshot，与上面建的 series 一致。
            //
            // 漏了它会有三个连锁后果（2026-11-30 审查实测）：
            //   ① ComicInfoProvider 刷新时按「父目录名」当 comic_id → 拿到桶名（1-50000），
            //      查不到元数据，这本书永远只有数字标题；
            //   ② 紧接着的 series 刷新会用「书名（=数字 id）」覆盖掉登记时写对的系列标题；
            //   ③ 删书走错分支（只删文件、留下空系列）、Kobo/搜索的单行本过滤也会漏掉它。
            oneshot = isOneshot,
          )
        seriesLifecycle.addBooks(series, listOf(book))
        bookId = book.id

        // 元数据：与扫描路径保持一致。外置库认识这本书就立刻刷新标题/标签
        // （纯查 PG，不打开归档）；不认识就不动，避免回落到读压缩包。
        // 少了这一步，界面上就只剩十六进制目录名。
        if (comicMetaRepository.isEnabled) {
          val site = comicMetaRepository.siteForPath(book.path)
          val relPath = comicMetaRepository.relPathFor(book.path)
          // 书级也用路径判定：多卷的 book.name 是 "1"/"2"，按名字查永远查不到
          val known = site != null && relPath != null && comicMetaRepository.comicIdForPath(site, relPath) != null
          if (known) taskEmitter.refreshBookMetadata(listOf(book))
        }
      }
      seriesId = series.id
    }
    } catch (e: Exception) {
      // 唯一键冲突（BOOK.ID / SERIES.URL 等）：说明并发的另一个请求先写成功了。
      // 重新查一次，存在就按 existed 返回；不存在则说明是真失败，继续抛。
      val existsNow = bookRepository.findByIdOrNull(probedBook.id) != null
      if (existsNow) {
        return RegisterResponse(status = "existed", bookId = probedBook.id, message = "并发登记，已存在")
      }
      throw e
    }

    // 2026-12-15：登记路径补 comic_meta 归档身份（12-14 批量登记 10.6 万本时漏了这一步）。
    //  - oneshot：work_id = volume_id = 漫画 id，seq=1（与 ComicMetaWriter 约定一致）
    //  - series：work_id = 系列目录名，seq = 卷号，volume_id 留空——登记路径没有源站章节 id，
    //    不能用卷号冒充（volume 表主键是 site+volume_id，会跨作品撞）。
    // 只在 archive_file 没有该 rel_path 时写，避免覆盖下载器写入的真实 volume_id。
    if (bookId != null) {
      runCatching {
        val site = comicMetaRepository.siteForPath(filePath)
        val relPath = comicMetaRepository.relPathFor(filePath)
        if (site != null && relPath != null && !comicMetaWriter.existsPath(site, relPath)) {
          val book = bookRepository.findByIdOrNull(bookId)
          val oneshot = filePath.toString().contains("/oneshots/")
          val workId =
            if (oneshot) filePath.nameWithoutExtension else filePath.parent?.fileName?.toString()
          val seq = if (oneshot) 1 else (book?.number ?: 0)
          if (!workId.isNullOrBlank() && seq > 0) {
            val workTitle = seriesId?.let { seriesMetadataRepository.findByIdOrNull(it)?.title }
            comicMetaWriter.record(
              ComicMetaWriter.Record(
                site = site,
                workId = workId,
                volumeId = if (oneshot) workId else null,
                seq = seq,
                relPath = relPath,
                bytes = book?.fileSize ?: 0L,
                layout = if (oneshot) "oneshots" else "series",
                bucket = null,
                workTitle = workTitle,
              ),
            )
          }
        }
      }.onFailure { log.warn(it) { "comic_meta 登记失败 $filePath" } }
    }

    return RegisterResponse(status = "created", seriesId = seriesId, bookId = bookId)
  }
}