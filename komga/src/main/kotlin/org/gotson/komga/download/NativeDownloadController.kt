package org.gotson.komga.download

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.beans.factory.annotation.Value
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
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
  private val backfill: SeriesMetaBackfill,
  private val analyzeBackfill: MediaAnalyzeBackfill,
  private val executor: DownloadExecutor,
  private val queue: DownloadQueue,
  private val taskEmitter: org.gotson.komga.application.tasks.TaskEmitter,
  private val bookRepository: org.gotson.komga.domain.persistence.BookRepository,
  private val comicMetaWriter: ComicMetaWriter,
  @param:Value("\${komga.download.wnacg.img-roots:qy0.ru,wnimg2.cfd,wnimg1.cfd,wnimg3.cfd,wnimg4.cfd}")
  private val imgRootsRaw: String,
  private val tuning: DownloadTuning,
  @param:Value("\${komga.download.upload-status-file:/data/downloads/upload_status.json}")
  private val uploadStatusFile: String,
  @param:Value("\${komga.download.integrity-status-file:/data/downloads/integrity_status.json}")
  private val integrityStatusFile: String,
  private val mediaRepository: org.gotson.komga.domain.persistence.MediaRepository,
) {
  /**
   * CUSTOM FORK 2026-12-12：待上传看门狗状态（由 mx 上的 uploader.py 每 20s 写一次 JSON）。
   * 直接透传文件内容，避免在 JVM 里再解析一遍。
   */
  @GetMapping("/upload-status")
  fun uploadStatus(): ResponseEntity<String> {
    val f = java.io.File(uploadStatusFile)
    if (!f.exists()) return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("""{"counts":{},"pending":[]}""")
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(f.readText())
  }

  /** 完整性巡检结果（每夜由 mx 上的 integrity_check.py 写入）。 */
  @GetMapping("/integrity-status")
  fun integrityStatus(): ResponseEntity<String> {
    val f = java.io.File(integrityStatusFile)
    if (!f.exists()) return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("""{"checked":0,"missingCount":0,"corruptCount":0}""")
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(f.readText())
  }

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
    val bytes = executor.fetchCoverCached(sourceId, comicId, imgRootsRaw.split(",").map { it.trim() }.filter { it.isNotBlank() })
      ?: return org.springframework.http.ResponseEntity
        .notFound()
        .header("Cache-Control", "public, max-age=300")
        .build()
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
    @RequestParam(required = false) title: String?,
  ): DownloadQueue.Job = queue.submit("oneshot", sourceId, comicId, chapterId, title)

  /** 入队：系列本（异步） */
  @PostMapping("/queue-series/{sourceId}/{seriesId}")
  fun enqueueSeries(
    @PathVariable sourceId: String,
    @PathVariable seriesId: String,
    @RequestParam(required = false) title: String?,
  ): DownloadQueue.Job = queue.submit("series", sourceId, seriesId, null, title)

  /**
   * CUSTOM FORK 2026-12-13：批量入队。搜索结果里勾一堆一次提交，
   * 服务端逐条 submit（已存在的会自动复用旧任务），返回实际新增/跳过数量。
   */
  @PostMapping("/queue-batch/{sourceId}")
  fun enqueueBatch(
    @PathVariable sourceId: String,
    @org.springframework.web.bind.annotation.RequestBody body: Map<String, Any?>,
  ): Map<String, Any?> {
    @Suppress("UNCHECKED_CAST")
    val items = (body["items"] as? List<Map<String, Any?>>) ?: emptyList()
    val allIds = items.mapNotNull { it["id"]?.toString()?.takeIf { id -> id.isNotBlank() } }
    val already = queue.pendingTargets(sourceId, allIds)
    var enqueued = 0
    var skipped = 0
    val errors = mutableListOf<String>()
    items.forEach { item ->
      val id = item["id"]?.toString()?.takeIf { it.isNotBlank() } ?: return@forEach
      if (id in already) {
        skipped++
        return@forEach
      }
      val kind = if (item["series"] == true) "series" else "oneshot"
      val title = item["name"]?.toString()
      runCatching { queue.submit(kind, sourceId, id, null, title) }
        .onSuccess { enqueued++ }
        .onFailure { errors += "$id: ${it.message}" }
    }
    return mapOf("enqueued" to enqueued, "skipped" to skipped, "errors" to errors.take(10))
  }

  /** 队列状态（前端轮询，兼容旧接口） */
  @GetMapping("/queue")
  fun queue(): List<DownloadQueue.Job> = queue.list()

  /** 暂停/恢复整个下载队列（跑完手上的任务再停，不打断页下载） */
  @PostMapping("/queue/pause")
  fun pauseQueue(): Map<String, Any?> = mapOf("paused" to queue.setPaused(true))

  @PostMapping("/queue/resume")
  fun resumeQueue(): Map<String, Any?> = mapOf("paused" to queue.setPaused(false))

  /** 队列统计：状态计数 + 失败按类型分组 */
  /**
   * 上传器上传完成后回传页清单（从本地 staging zip 读出来，不碰 CD2）：
   * 直接把 media 置 READY + pages，免去「上传完再从云盘回源分析」那一步。
   */
  @PostMapping("/media/pages/{bookId}")
  fun applyPages(
    @PathVariable bookId: String,
    @org.springframework.web.bind.annotation.RequestBody body: Map<String, Any?>,
  ): Map<String, Any?> {
    val raw = (body["pages"] as? List<*>) ?: emptyList<Any?>()
    if (raw.isEmpty()) {
      throw org.springframework.web.server.ResponseStatusException(
        org.springframework.http.HttpStatus.BAD_REQUEST, "pages 为空",
      )
    }
    val clean =
      raw.mapNotNull { e ->
        val m = e as? Map<*, *> ?: return@mapNotNull null
        val fn = m["fileName"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val mt =
          m["mediaType"]?.toString()?.takeIf { it.isNotBlank() } ?: when (fn.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
          }
        org.gotson.komga.domain.model.BookPage(
          fileName = fn,
          mediaType = mt,
          fileSize = (m["fileSize"] as? Number)?.toLong(),
        )
      }
    if (clean.isEmpty()) {
      throw org.springframework.web.server.ResponseStatusException(
        org.springframework.http.HttpStatus.BAD_REQUEST, "没有有效页",
      )
    }
    val media =
      mediaRepository.findByIdOrNull(bookId) ?: throw org.springframework.web.server.ResponseStatusException(
        org.springframework.http.HttpStatus.NOT_FOUND, "media 不存在",
      )
    mediaRepository.update(
      media.copy(
        status = org.gotson.komga.domain.model.Media.Status.READY,
        pageCount = clean.size,
        pages = clean,
        mediaType = media.mediaType ?: "application/vnd.comicbook+zip",
      ),
    )
    return mapOf("bookId" to bookId, "pageCount" to clean.size)
  }

  @GetMapping("/queue/stats")
  fun queueStats(): Map<String, Any?> = queue.stats()

  /** 队列总览：统计 + 最近任务合并一次返回（前端 5s 轮询从 2 个请求降为 1 个） */
  @GetMapping("/queue/overview")
  fun queueOverview(
    @RequestParam(defaultValue = "100") limit: Int,
  ): Map<String, Any?> =
    mapOf(
      "stats" to queue.stats(),
      "jobs" to queue.list(limit.coerceIn(1, 100)),
    )

  /** 分页列表：state 可选，运行中优先 */
  @GetMapping("/queue/page")
  fun queuePage(
    @RequestParam(required = false) state: String?,
    @RequestParam(defaultValue = "50") limit: Int,
    @RequestParam(defaultValue = "0") offset: Int,
  ): Map<String, Any?> = queue.page(state, limit, offset)

  /** 批量重试：ids 或 errorKind 二选一 */
  @PostMapping("/queue/retry-batch")
  fun retryBatch(
    @RequestParam(required = false) ids: String?,
    @RequestParam(required = false) errorKind: String?,
  ): Map<String, Any?> {
    val idList = ids?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()
    return mapOf("retried" to queue.retryBatch(idList, errorKind))
  }

  /** 任务详情：带页级状态（0=待下 1=完成 2=失败），列表接口不返回这一长串 */
  @GetMapping("/queue/{jobId}")
  fun jobDetail(
    @PathVariable jobId: String,
  ): Map<String, Any?> {
    val job = queue.detail(jobId) ?: throw org.springframework.web.server.ResponseStatusException(
      org.springframework.http.HttpStatus.NOT_FOUND, "任务不存在"
    )
    // page_states 存的是 "页码:状态"，解析成「按页号索引的状态数组」（0 待下 1 完成 2 失败）
    val pages = IntArray(job.pages)
    job.pageStates
      ?.split(",")
      ?.forEach { pair ->
        val parts = pair.split(":")
        val idx = parts.getOrNull(0)?.toIntOrNull()
        val st = parts.getOrNull(1)?.toIntOrNull()
        if (idx != null && st != null && idx in pages.indices) pages[idx] = st
      }
    return mapOf("job" to job, "pages" to pages.toList())
  }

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
    val ids = processed.mapNotNull { it["id"]?.toString() }
    val downloaded = comicMetaWriter.existingWorkIds(sourceId, ids)
    // CUSTOM FORK 2026-12-13：队列里已有的也打标记，刷新页面后状态不丢
    val pendingSet = queue.pendingTargets(sourceId, ids)
    val flagged =
      processed.map {
        val id = it["id"]?.toString()
        it + ("downloaded" to (id in downloaded)) + ("queued" to (id in pendingSet))
      }
    // rawCount：站内这一页的原始条数（过滤生肉后 docs 可能变少，前端据此判断还有没有下一页）
    return result +
      ("docs" to flagged) +
      ("rawCount" to docs.size) +
      ("chineseFiltered" to docs.count { it["chinese"] == true })
  }

  /** 媒体分析回填：把 media.status=UNKNOWN 的书补成 READY（阅读器/缩略图都依赖它） */
  @PostMapping("/analyze/start")
  fun analyzeStart(
    @RequestParam(required = false) library: String?,
    @RequestParam(defaultValue = "2") workers: Int,
    @RequestParam(defaultValue = "1000000") maxItems: Int,
  ): Map<String, Any?> = mapOf("started" to analyzeBackfill.start(library, workers, maxItems))

  @PostMapping("/analyze/stop")
  fun analyzeStop(): Map<String, Any?> {
    analyzeBackfill.stop()
    return mapOf("stopping" to true)
  }

  @GetMapping("/analyze/status")
  fun analyzeStatus(): List<Map<String, Any?>> = analyzeBackfill.status()

  /** 元数据回填：启动/停止/状态（后台线程，按源站 detail 接口逐条补） */
  @PostMapping("/backfill/{sourceId}/start")
  fun backfillStart(
    @PathVariable sourceId: String,
    @RequestParam(defaultValue = "400") delayMs: Long,
    @RequestParam(defaultValue = "100000") maxItems: Int,
    @RequestParam(defaultValue = "1") workers: Int,
  ): Map<String, Any?> = mapOf("started" to backfill.start(sourceId, delayMs, maxItems, workers))

  @PostMapping("/backfill/stop")
  fun backfillStop(
    @RequestParam(required = false) sourceId: String?,
  ): Map<String, Any?> {
    backfill.stop(sourceId)
    return mapOf("stopping" to (sourceId ?: "all"))
  }

  @GetMapping("/backfill/status")
  fun backfillStatus(): List<Map<String, Any?>> = backfill.status()

  /** 最新作品（增量发现）：pica 空关键词最新优先，jm /latest */
  @GetMapping("/latest/{sourceId}")
  fun latest(
    @PathVariable sourceId: String,
    @RequestParam(defaultValue = "1") page: Int,
  ): List<Map<String, Any?>> {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    return source.latest(page)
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

  /** 读当前图片并发 / 队列线程数 */
  @GetMapping("/tuning")
  fun tuning(): Map<String, Int> =
    mapOf(
      "images" to tuning.images.get(),
      "workers" to tuning.workers.get(),
      "maxWorkers" to tuning.maxWorkers,
      "defaultImages" to tuning.defaultImages,
      "defaultWorkers" to tuning.defaultWorkers,
    )

  /** 热修改并发：/api/v1/download/native/tuning?images=16&workers=4（立即生效，不重启） */
  @PostMapping("/tuning")
  fun setTuning(
    @RequestParam(required = false) images: Int?,
    @RequestParam(required = false) workers: Int?,
  ): Map<String, Int> {
    images?.let { tuning.images.set(it.coerceIn(1, 64)) }
    workers?.let { tuning.workers.set(it.coerceIn(1, tuning.maxWorkers)) }
    return tuning()
  }
}
