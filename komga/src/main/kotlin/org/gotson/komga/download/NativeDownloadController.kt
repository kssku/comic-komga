package org.gotson.komga.download

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.beans.factory.annotation.Value
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 原生下载接口（M1）：不经过 mangrab，直接在 Komga 进程内取源站数据。
 *
 * 路径带 `native` 前缀，便于和还在用代理的旧接口并存一段时间；
 * 等搜索/下载/队列都移植完，再把 /api/v1/download/ 下的接口整体切过来。
 */
@RestController
@RequestMapping("/api/v1/download/native")
class NativeDownloadController(
  private val sources: DownloadSources,
  private val executor: DownloadExecutor,
  private val queue: DownloadQueue,
  private val taskEmitter: org.gotson.komga.application.tasks.TaskEmitter,
  private val bookRepository: org.gotson.komga.domain.persistence.BookRepository,
  private val comicMetaWriter: ComicMetaWriter,
  @param:Value("\${komga.download.wnacg.img-roots:qy0.ru,wnimg2.cfd,wnimg1.cfd,wnimg3.cfd,wnimg4.cfd}")
  private val imgRootsRaw: String,
) {
  @GetMapping("/sources")
  fun sources(): List<DownloadSourceInfo> =
    sources.sources.map {
      DownloadSourceInfo(id = it.id, displayName = it.displayName, isCurrent = false, hasPublishPage = false)
    }

  /**
   * 封面代理：下载页/前端统一走这里，服务端按源的出口取图（含正文首图回退）。
   * 带 1 小时缓存头，避免每次滚动都打源站。
   */
  @GetMapping("/cover/{sourceId}/{comicId}")
  fun cover(
    @PathVariable sourceId: String,
    @PathVariable comicId: String,
  ): org.springframework.http.ResponseEntity<ByteArray> {
    val bytes = executor.fetchCover(sourceId, comicId, imgRootsRaw.split(",").map { it.trim() }.filter { it.isNotBlank() })
      ?: return org.springframework.http.ResponseEntity.notFound().build()
    return org.springframework.http.ResponseEntity
      .ok()
      .header("Cache-Control", "public, max-age=3600")
      .header("Content-Type", org.springframework.http.MediaType.IMAGE_JPEG_VALUE)
      .body(bytes)
  }

  /** 生成封面（用于补历史新书的封面；异步任务） */
  @PostMapping("/thumbnail/{bookId}")
  fun thumbnail(
    @PathVariable bookId: String,
  ): Map<String, Any> {
    // media.status=UNKNOWN 时直接出封面会抛 MediaNotReadyException：先分析再出图
    bookRepository.findByIdOrNull(bookId)?.let { book ->
      taskEmitter.analyzeBook(book, force = true)
      taskEmitter.generateBookThumbnail(listOf(bookId))
    }
    return mapOf("queued" to true, "bookId" to bookId)
  }

  /** 入队：单行本（异步） */
  @PostMapping("/queue/{sourceId}/{comicId}")
  fun enqueue(
    @PathVariable sourceId: String,
    @PathVariable comicId: String,
    @RequestParam(required = false) chapterId: String?,
  ): DownloadQueue.Job = queue.submit("oneshot", sourceId, comicId, chapterId)

  /** 入队：系列本（异步） */
  @PostMapping("/queue-series/{sourceId}/{seriesId}")
  fun enqueueSeries(
    @PathVariable sourceId: String,
    @PathVariable seriesId: String,
  ): DownloadQueue.Job = queue.submit("series", sourceId, seriesId)

  /** 队列状态（前端轮询） */
  @GetMapping("/queue")
  fun queue(): List<DownloadQueue.Job> = queue.list()

  @PostMapping("/queue/cleanup")
  fun cleanup(
    @RequestParam(defaultValue = "Done") state: String,
  ): Map<String, Any?> {
    val states = state.split(",").map { it.trim() }.filter { it.isNotBlank() }
    return mapOf("deleted" to queue.cleanup(states))
  }

  @PostMapping("/queue/{jobId}/retry")
  fun retry(
    @PathVariable jobId: String,
  ): Map<String, Any?> = mapOf("retried" to queue.retry(jobId))

  @PostMapping("/queue/{jobId}/cancel")
  fun cancel(
    @PathVariable jobId: String,
  ): Map<String, Any> = mapOf("cancelled" to queue.cancel(jobId))

  /** 系列本：逐章下载 → {site}/series/{bucket}/{id}/{order}.cbz，并自动登记 */
  @PostMapping("/fetch-series/{sourceId}/{seriesId}")
  fun fetchSeries(
    @PathVariable sourceId: String,
    @PathVariable seriesId: String,
  ): DownloadExecutor.SeriesResult =
    executor.fetchSeries(sourceId, seriesId, imgRootsRaw.split(",").map { it.trim() }.filter { it.isNotBlank() })

  /** 执行下载：取图 → CBZ → 落盘（同步；M3 再改成队列） */
  @PostMapping("/fetch/{sourceId}/{comicId}")
  fun fetch(
    @PathVariable sourceId: String,
    @PathVariable comicId: String,
    @RequestParam(required = false) chapterId: String?,
  ): DownloadExecutor.Result =
    executor.fetch(sourceId, comicId, chapterId, imgRootsRaw.split(",").map { it.trim() }.filter { it.isNotBlank() })

  @GetMapping("/search/{sourceId}")
  fun search(
    @PathVariable sourceId: String,
    @RequestParam keyword: String,
    @RequestParam(defaultValue = "1") page: Int,
    /** 只要汉化/中文（wnacg 主要靠它筛掉日文原版） */
    @RequestParam(defaultValue = "false") chineseOnly: Boolean,
    /** 汉化优先排序（默认开） */
    @RequestParam(defaultValue = "true") preferChinese: Boolean,
  ): Map<String, Any?> {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    val result = source.search(keyword, page)
    @Suppress("UNCHECKED_CAST")
    val docs = (result["docs"] as? List<Map<String, Any?>>) ?: emptyList()
    var processed = docs
    if (chineseOnly) processed = processed.filter { it["chinese"] == true }
    if (preferChinese) processed = processed.sortedByDescending { it["chinese"] == true }
    // CUSTOM FORK: 已下载过的书打标记，前端不再提供下载按钮
    val downloaded = comicMetaWriter.existingWorkIds(sourceId, processed.mapNotNull { it["id"]?.toString() })
    val flagged = processed.map { it + ("downloaded" to (it["id"]?.toString() in downloaded)) }
    return result + ("docs" to flagged) + ("chineseFiltered" to docs.count { it["chinese"] == true })
  }

  @GetMapping("/detail/{sourceId}/{comicId}")
  fun detail(
    @PathVariable sourceId: String,
    @PathVariable comicId: String,
  ): Map<String, Any?> {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    return source.detail(comicId)
  }

  @GetMapping("/chapters/{sourceId}/{seriesId}")
  fun chapters(
    @PathVariable sourceId: String,
    @PathVariable seriesId: String,
  ): List<DownloadChapter> {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    return source.chapters(seriesId)
  }

  @GetMapping("/pages/{sourceId}/{comicId}")
  fun pages(
    @PathVariable sourceId: String,
    @PathVariable comicId: String,
    @RequestParam(required = false) chapterId: String?,
  ): List<String> {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    return source.pages(comicId, chapterId)
  }
}
