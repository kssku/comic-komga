package org.gotson.komga.infrastructure.metadata.comicrack

import com.fasterxml.jackson.dataformat.xml.XmlMapper
import io.github.oshai.kotlinlogging.KotlinLogging
import org.apache.commons.validator.routines.ISBNValidator
import org.gotson.komga.domain.model.Author
import org.gotson.komga.domain.model.BCP47TagValidator
import org.gotson.komga.domain.model.BookMetadataPatch
import org.gotson.komga.domain.model.BookMetadataPatchCapability
import org.gotson.komga.domain.model.BookWithMedia
import org.gotson.komga.domain.model.Library
import org.gotson.komga.domain.model.MetadataPatchTarget
import org.gotson.komga.domain.model.NotableEntity
import org.gotson.komga.domain.model.SeriesMetadata
import org.gotson.komga.domain.model.SeriesMetadataPatch
import org.gotson.komga.domain.model.WebLink
import org.gotson.komga.domain.service.BookAnalyzer
import org.gotson.komga.infrastructure.metadata.BookMetadataProvider
import org.gotson.komga.infrastructure.metadata.SeriesMetadataFromBookProvider
import org.gotson.komga.infrastructure.metadata.comicrack.dto.ComicInfo
import org.gotson.komga.infrastructure.metadata.comicrack.dto.Manga
import org.gotson.komga.infrastructure.metadata.comicmeta.ComicMetaRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.net.URI
import java.nio.file.Files
import java.time.LocalDate

private val logger = KotlinLogging.logger {}

private const val COMIC_INFO = "ComicInfo.xml"

@Service
class ComicInfoProvider(
  @param:Autowired(required = false) private val mapper: XmlMapper = XmlMapper(),
  private val bookAnalyzer: BookAnalyzer,
  private val isbnValidator: ISBNValidator,
  private val comicMetaRepository: ComicMetaRepository,
) : BookMetadataProvider,
  SeriesMetadataFromBookProvider {
  override val capabilities =
    setOf(
      BookMetadataPatchCapability.TITLE,
      BookMetadataPatchCapability.SUMMARY,
      BookMetadataPatchCapability.NUMBER,
      BookMetadataPatchCapability.NUMBER_SORT,
      BookMetadataPatchCapability.RELEASE_DATE,
      BookMetadataPatchCapability.AUTHORS,
      BookMetadataPatchCapability.NOTABLE_ENTITIES,
      BookMetadataPatchCapability.READ_LISTS,
      BookMetadataPatchCapability.LINKS,
      BookMetadataPatchCapability.TAGS,
    )

  override fun getBookMetadataFromBook(book: BookWithMedia): BookMetadataPatch? {
    // CUSTOM FORK (2026-12-07)：多卷作品不要做「书级」元数据覆盖。
    // comic_meta 里只有系列级标题（archive_file 把章节路径映射到系列 id），
    // 套到每卷上会让 10 卷全叫同一个名字；卷标题保持卷号（1/2/3…）才是对的。
    if (!book.book.oneshot) return null

    // Prefer the external comic metadata database when configured: it provides
    // title and tags WITHOUT opening the book archive, so metadata refresh never
    // triggers a download from the cloud drive. Falls back to the embedded XML.
    val site = comicMetaRepository.siteForPath(book.book.path)
    // CUSTOM FORK (2026-11-29 FIX): comic_id 不是文件名。
    //
    // oneshots 布局：文件名就是 comic_id（`<id>.cbz`），直接用 name。
    // series  布局：文件名是**卷号**（`1.cbz` / `2.cbz`），comic_id 是**父目录名**。
    // 拿 "1" 去查 {site}_volumes 会命中一个毫不相干的作品，把别人的标题贴上来，
    // 而且 fromMeta != null 会提前返回，连正确嵌入的 ComicInfo 也读不到。
    // 这正是「多卷被当成单行本」事故的另一半根因。
    // CUSTOM FORK (2026-12-07)：PG 版元数据的 comic_id 是**章节 id**，靠 archive_file.rel_path
    // 映射（`wnacg/series/.../410044/1.cbz` → 157152）。文件名/父目录名只作为老库的兜底。
    val relPath = comicMetaRepository.relPathFor(book.book.path)
    val comicIdFromPath = if (site != null && relPath != null) comicMetaRepository.comicIdForPath(site, relPath) else null
    val comicId = if (book.book.oneshot) book.book.name else (book.book.path.parent?.fileName?.toString() ?: book.book.name)
    val fromMeta =
      when {
        site != null && comicIdFromPath != null -> comicMetaRepository.findBookMetadata(site, comicIdFromPath)
        site != null -> comicMetaRepository.findBookMetadata(site, comicId)
        else -> comicMetaRepository.findBookMetadata(comicId)
      }
    fromMeta?.let { return it }

    // CUSTOM FORK: the comic-meta database owns this book (path under its root, known source) but
    // has no row for it. Do NOT fall back to the archive: reading one XML entry out of a CBZ on a
    // 115/CloudDrive2 FUSE mount downloads the whole file from the cloud, which is exactly the
    // storm that made a full rescan take days. An unknown book keeps the metadata it already has.
    if (comicMetaRepository.isComicMetaManaged(book.book.path)) return null

    getComicInfo(book)?.let { comicInfo ->
      val releaseDate =
        comicInfo.year?.let {
          LocalDate.of(comicInfo.year!!, comicInfo.month ?: 1, comicInfo.day ?: 1)
        }

      val authors =
        buildList {
          comicInfo.writer?.splitWithRole("writer")?.let { addAll(it) }
          comicInfo.penciller?.splitWithRole("penciller")?.let { addAll(it) }
          comicInfo.inker?.splitWithRole("inker")?.let { addAll(it) }
          comicInfo.colorist?.splitWithRole("colorist")?.let { addAll(it) }
          comicInfo.letterer?.splitWithRole("letterer")?.let { addAll(it) }
          comicInfo.coverArtist?.splitWithRole("cover")?.let { addAll(it) }
          comicInfo.editor?.splitWithRole("editor")?.let { addAll(it) }
          comicInfo.translator?.splitWithRole("translator")?.let { addAll(it) }
        }

      val notableEntities =
        buildList {
          comicInfo.locations?.splitWithKind("location")?.let { addAll(it) }
          comicInfo.teams?.splitWithKind("team")?.let { addAll(it) }
          comicInfo.characters?.splitWithKind("character")?.let { addAll(it) }
        }

      val readLists =
        buildList {
          if (!comicInfo.alternateSeries.isNullOrBlank()) {
            add(
              BookMetadataPatch.ReadListEntry(
                comicInfo.alternateSeries!!,
                comicInfo.alternateNumber?.toIntOrNull(),
              ),
            )
          }

          comicInfo.storyArc?.let { value ->
            // get list of arcs and corresponding number, split by `,`
            val arcs = value.split(",").map { it.trim().ifBlank { null } }
            val numbers = comicInfo.storyArcNumber?.split(",")?.map { it.trim().toIntOrNull() }

            if (!numbers.isNullOrEmpty()) {
              // if there is associated numbers, add each valid association as a read list entry
              (arcs zip numbers).forEach { (arc, number) ->
                if (arc != null && number != null) add(BookMetadataPatch.ReadListEntry(arc, number))
              }
            } else {
              // if there is no numbers, only use the arcs name
              addAll(arcs.filterNotNull().map { BookMetadataPatch.ReadListEntry(it) })
            }
          }
        }

      val links =
        comicInfo.web
          ?.split(" ")
          ?.filter { it.isNotBlank() }
          ?.mapNotNull {
            try {
              URI(it.trim()).let { uri -> WebLink(uri.host, uri) }
            } catch (e: Exception) {
              logger.error(e) { "Could not parse Web element as valid URI: $it" }
              null
            }
          }

      val tags = comicInfo.tags?.split(',')?.mapNotNull { it.trim().lowercase().ifBlank { null } }

      val isbn = comicInfo.gtin?.let { isbnValidator.validate(it) }

      return BookMetadataPatch(
        title = comicInfo.title?.ifBlank { null },
        summary = comicInfo.summary?.ifBlank { null },
        number = comicInfo.number?.ifBlank { null },
        numberSort = comicInfo.number?.toFloatOrNull(),
        releaseDate = releaseDate,
        authors = authors.ifEmpty { null },
        notableEntities = notableEntities.ifEmpty { null },
        readLists = readLists,
        links = links?.ifEmpty { null },
        tags = if (!tags.isNullOrEmpty()) tags.toSet() else null,
        isbn = isbn,
      )
    }
    return null
  }

  override val supportsAppendVolume = true

  override fun getSeriesMetadataFromBook(
    book: BookWithMedia,
    appendVolumeToTitle: Boolean,
    importExternalXml: Boolean,
  ): SeriesMetadataPatch? {
    // CUSTOM FORK: a one-shot archive carries no ComicInfo <Series> that is meaningful as a
    // Komga series name (it holds the author or the scanlation group). Use the external
    // comic-meta title instead, which costs no archive read.
    // CUSTOM FORK (2026-11-30 FIX)：oneshot 与 series 统一走「正确的 comic_id」。
    //
    // 原来只有 oneshot 分支查 PG：series 布局落到 getComicInfo（读归档 XML），
    // 而没分析过的书 media.files 为空 → 直接 null → 系列标题永远是数字目录名。
    // 现在两条布局都先查 PG（一次查询，不碰挂载），命中就连 summary 一起返回。
    //
    // comic_id 口径：oneshot = 文件名；series = 父目录名（= 系列 id）。
    val seriesComicId =
      if (book.book.oneshot) book.book.name
      else book.book.path.parent?.fileName?.toString() ?: book.book.name
    val seriesSite = comicMetaRepository.siteForPath(book.book.path)
    // 同上：优先按 rel_path 还原真实 comic_id
    val seriesRelPath = comicMetaRepository.relPathFor(book.book.path)
    val seriesComicIdFromPath =
      if (seriesSite != null && seriesRelPath != null) comicMetaRepository.comicIdForPath(seriesSite, seriesRelPath) else null
    val seriesMeta =
      when {
        seriesSite != null && seriesComicIdFromPath != null -> comicMetaRepository.findBookMetadata(seriesSite, seriesComicIdFromPath)
        seriesSite != null -> comicMetaRepository.findBookMetadata(seriesSite, seriesComicId)
        else -> comicMetaRepository.findBookMetadata(seriesComicId)
      }
    seriesMeta?.title?.let { title ->
      return SeriesMetadataPatch(
        title = title,
        titleSort = title,
        status = null,
        summary = seriesMeta.summary?.let { stripHtml(it) }?.ifBlank { null },
        tags = seriesMeta.tags,
        readingDirection = null,
        publisher = null,
        ageRating = null,
        language = null,
        genres = null,
        totalBookCount = null,
        collections = emptySet(),
      )
    }
    // 外置库管着这本书但没有这行：不要回落到读归档（云端 FUSE 上等于整包下载）。
    if (comicMetaRepository.isComicMetaManaged(book.book.path)) return null

    getComicInfo(book, importExternalXml)?.let { comicInfo ->
      val readingDirection =
        when (comicInfo.manga) {
          Manga.NO -> SeriesMetadata.ReadingDirection.LEFT_TO_RIGHT
          Manga.YES_AND_RIGHT_TO_LEFT -> SeriesMetadata.ReadingDirection.RIGHT_TO_LEFT
          else -> null
        }

      val genres = comicInfo.genre?.split(',')?.mapNotNull { it.trim().ifBlank { null } }
      val series = if (appendVolumeToTitle) computeSeriesFromSeriesAndVolume(comicInfo.series, comicInfo.volume) else comicInfo.series

      return SeriesMetadataPatch(
        title = series,
        titleSort = series,
        status = null,
        summary = null,
        readingDirection = readingDirection,
        publisher = comicInfo.publisher?.ifBlank { null },
        ageRating = comicInfo.ageRating?.ageRating,
        language = if (comicInfo.languageISO != null && BCP47TagValidator.isValid(comicInfo.languageISO!!)) BCP47TagValidator.normalize(comicInfo.languageISO!!) else null,
        genres = if (!genres.isNullOrEmpty()) genres.toSet() else null,
        totalBookCount = comicInfo.count,
        collections =
          comicInfo.seriesGroup
            ?.split(',')
            ?.mapNotNull { it.trim().ifBlank { null } }
            ?.toSet() ?: emptySet(),
      )
    }
    return null
  }

  override fun shouldLibraryHandlePatch(
    library: Library,
    target: MetadataPatchTarget,
  ): Boolean =
    when (target) {
      MetadataPatchTarget.BOOK -> library.importComicInfoBook
      MetadataPatchTarget.SERIES -> library.importComicInfoSeries
      MetadataPatchTarget.READLIST -> library.importComicInfoReadList
      MetadataPatchTarget.COLLECTION -> library.importComicInfoCollection
    }

  private fun getComicInfo(
    book: BookWithMedia,
    importExternalXml: Boolean = false,
  ): ComicInfo? {
    try {
      if (importExternalXml) {
        readExternalComicInfo(book)?.let { return it }
      }

      if (book.media.files.none { it.fileName == COMIC_INFO }) {
        logger.debug { "Book does not contain any $COMIC_INFO file: $book" }
        return null
      }

      val fileContent = bookAnalyzer.getFileContent(book, COMIC_INFO)
      return mapper.readValue(fileContent, ComicInfo::class.java)
    } catch (e: Exception) {
      logger.error(e) { "Error while retrieving metadata from $COMIC_INFO" }
      return null
    }
  }

  /**
   * Reads a [COMIC_INFO] file sitting next to the book archive on disk,
   * instead of the one embedded inside the archive.
   */
  private fun readExternalComicInfo(book: BookWithMedia): ComicInfo? {
    val external = book.book.path.resolveSibling(COMIC_INFO)
    if (!Files.isRegularFile(external)) return null

    logger.debug { "Reading external $COMIC_INFO: $external" }
    return Files.newInputStream(external).use { mapper.readValue(it, ComicInfo::class.java) }
  }

  private fun String.splitWithRole(role: String) =
    split(',').mapNotNull { it.trim().ifBlank { null } }.let { list ->
      if (list.isNotEmpty()) list.map { Author(it, role) } else null
    }

  private fun String.splitWithKind(kind: String) =
    split(',').mapNotNull { it.trim().ifBlank { null } }.let { list ->
      if (list.isNotEmpty()) list.map { NotableEntity(kind, it) } else null
    }
}

fun computeSeriesFromSeriesAndVolume(
  series: String?,
  volume: Int?,
): String? =
  series?.ifBlank { null }?.let { s ->
    s + (volume?.let { if (it != 1) " ($it)" else "" } ?: "")
  }
/**
 * 源站简介常混着抓取残留的 HTML（`<p id="rm-state" style=...>`、`&nbsp;`、多余空行）。
 * 直接写进 Komga 会在简介栏里显示成一堆标签，所以入库前先洗一遍：
 *   1. 去掉 script/style 段与所有标签；
 *   2. 解常见 HTML 实体（不引入第三方库，够用即可）；
 *   3. 折叠连续空白、限制长度（Komga 的 summary 列不需要千字长文）。
 *
 * 只做「安全清洗」，不做语义改写：抓不到正文就保持原样截断。
 */
private fun stripHtml(input: String): String {
  var text = input
  text = text.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
  text = text.replace(Regex("(?s)<[^>]+>"), " ")
  text = text
    .replace("&nbsp;", " ")
    .replace("&amp;", "&")
    .replace("&lt;", "<")
    .replace("&gt;", ">")
    .replace("&quot;", "\"")
    .replace("&#39;", "'")
  text = text.replace(Regex("[\\t\\x0B\\f\\r ]+"), " ")
  text = text.replace(Regex("\\n{3,}"), "\n\n")
  return text.trim().take(4000)
}
