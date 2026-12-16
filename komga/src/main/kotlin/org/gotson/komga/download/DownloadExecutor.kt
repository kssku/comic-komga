package org.gotson.komga.download

import org.slf4j.LoggerFactory
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.net.InetSocketAddress
import java.net.ProxySelector
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 下载执行器：取图 → 临时目录 → CBZ → 落盘 → 自动登记（M2）。
 *
 * 统一布局（2026-12-17 起所有源、所有任务都只有这一种）：
 *  - `{site}/series/{bucket}/{workId}/{order}.cbz`（单本 = 1 本的第 1 章，`1.cbz`）
 *  - 不再产生 `{site}/oneshots/...`；老 oneshots 由后台迁移任务逐步转到 series
 * bucket = 按 comicId 每 5 万一段（如 400001-450000）。
 *
 * 网络：wnacg 的图片 CDN 需要代理（`komga.download.proxy`）；CDN 对并发敏感，
 * 默认并发 2，并对 429 做退避。
 */
@Service
class DownloadExecutor(
  private val sources: DownloadSources,
  private val libraryRepository: org.gotson.komga.domain.persistence.LibraryRepository,
  private val registerBookController: org.gotson.komga.interfaces.api.rest.RegisterBookController,
  private val mediaRepository: org.gotson.komga.domain.persistence.MediaRepository,
  private val comicMetaWriter: ComicMetaWriter,
  private val tuning: DownloadTuning,

  @param:Value("\${komga.download.output-root:/content}")
  private val outputRoot: String,
  @param:Value("\${komga.download.covers-root:/covers}")
  private val coversRoot: String,
  // CUSTOM FORK: wnacg 图床的 TLS 指纹会拒掉 JVM 客户端，改由本机取图服务代取
  @param:Value("\${komga.download.wnacg.fetch-proxy:http://192.168.31.154:8899/fetch?u=}")
  private val wnacgFetchProxy: String = "",
  // CUSTOM FORK 2026-12-14：pica 图床（storage1/storage-b）同样被 DNS 污染，
  // 且只有 Cloudflare 边缘 IP 能取到图 —— 统一走本机 helper（DoH + curl --resolve）。
  @param:Value("\${komga.download.pica.image-proxy:}")
  private val picaImageProxy: String = "",
  @param:Value("\${komga.download.proxy:}")
  private val proxyUrl: String,
  // CUSTOM FORK 2026-12-11: 多节点同时下载——逗号分隔的代理列表，按页轮询分摊到各节点
  @param:Value("\${komga.download.proxies:}")
  private val proxiesRaw: String = "",
  // jm 图片 CDN 按区域下发，非 CN 出口拿不到图；默认直连
  @param:Value("\${komga.download.jm.image-proxy:}")
  private val jmImageProxy: String = "",
  // CUSTOM FORK 2026-12-16：jm 官方站图床（国内直连实测 200），根域列表逗号分隔；
  // 连同 cdn-msp / cdn-msp2 / cdn-msp3 三个子域一起轮换，不再依赖 7920 代理。
  @param:Value("\${komga.download.jm.image-roots:jmcomic-zzz.one,jmcomic-zzz.org,comic18j-kiki.com}")
  private val jmImageRootsRaw: String = "jmcomic-zzz.one,jmcomic-zzz.org,comic18j-kiki.com",
  // CUSTOM FORK 2026-12-16：官方剩余分流入口（国际 18comic.vip / 分流1 fufi / 分流2 bubu）只能走代理；
  // 直连 9 入口全部失败后兜底用，不参与首轮直连
  @param:Value("\${komga.download.jm.fallback-proxy:}")
  private val jmFallbackProxy: String = "",
  @param:Value("\${komga.download.jm.proxy-image-roots:18comic.vip,comic18j-fufi.com,comic18j-bubu.com}")
  private val jmProxyImageRootsRaw: String = "18comic.vip,comic18j-fufi.com,comic18j-bubu.com",
  @param:Value("\${komga.download.wnacg.img-roots:qy0.ru,wnimg2.cfd,wnimg1.cfd,wnimg3.cfd,wnimg4.cfd}")
  private val defaultImgRootsRaw: String = "qy0.ru",
  @param:Value("\${komga.download.concurrency:2}")
  private val concurrency: Int,
  @param:Value("\${komga.download.timeout-seconds:60}")
  private val timeoutSeconds: Long,
  // CUSTOM FORK 2026-12-13：封面单独的超时（搜索页要快，不能按正文的 60s 等）
  @param:Value("\${komga.download.cover-timeout-seconds:6}")
  private val coverTimeoutSeconds: Long = 6,
) {
  private val logger = LoggerFactory.getLogger(javaClass)

  /** jm 官方图床入口列表：rout 0=zzz.one, 1=zzz.org, 2=kiki，每个根域 3 个子域，共 9 个 */
  private val jmHosts: List<String> by lazy {
    val roots =
      jmImageRootsRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }
        .ifEmpty { listOf("jmcomic-zzz.one", "jmcomic-zzz.org", "comic18j-kiki.com") }
    val subs = listOf("cdn-msp", "cdn-msp2", "cdn-msp3")
    roots.flatMap { r -> subs.map { "$it.$r" } }
  }

  /** 官方代理分流入口：18comic.vip / fufi / bubu 各 3 个子域，共 9 个（只能经代理） */
  private val jmProxyHosts: List<String> by lazy {
    val roots =
      jmProxyImageRootsRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }
        .ifEmpty { listOf("18comic.vip", "comic18j-fufi.com", "comic18j-bubu.com") }
    val subs = listOf("cdn-msp", "cdn-msp2", "cdn-msp3")
    roots.flatMap { r -> subs.map { "$it.$r" } }
  }

  data class Result(
    val sourceId: String,
    val comicId: String,
    val chapterId: String?,
    val pages: Int,
    val bytes: Long,
    val path: String?,
    val registered: String?,
  )

  data class SeriesResult(
    val sourceId: String,
    val seriesId: String,
    val chapters: Int,
    val bytes: Long,
    val paths: List<String>,
    val failures: List<String> = emptyList(),
  )

  // ── 对外：单行本 ───────────────────────────────────────────
  fun fetch(
    sourceId: String,
    comicId: String,
    chapterId: String?,
    imgRoots: List<String> = emptyList(),
    progress: ((done: Int, failed: Int, total: Int, states: String, bytes: Long) -> Unit)? = null,
    isCancelled: () -> Boolean = { false },
  ): Result {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    // CUSTOM FORK: 已下载过的书直接跳过，避免重复占用带宽与重复登记。
    if (chapterId == null && comicMetaWriter.exists(sourceId, comicId, comicId)) {
      logger.info("已下载过，跳过 {} {}", sourceId, comicId)
      return Result(sourceId, comicId, null, 0, 0, null, "已存在，跳过")
    }
    val pages = source.pages(comicId, chapterId).mapIndexed { i, u -> normalizeImageUrl(u, imgRoots, i, sourceId) }
    if (pages.isEmpty()) throw IllegalStateException("没有取到图片列表")

    val tmp = Files.createTempDirectory("komga-dl-")
    try {
      val descrambler = jmDescrambler(source, chapterId ?: comicId)
      val proxy = if (sourceId == "jm") jmImageProxy else null
      val files = downloadPages(pages, imgRoots, tmp, proxy, descrambler, sourceId, progress, isCancelled)
      val bucket = bucketOfComic(source, comicId)
      val cbz = packOneshot(sourceId, comicId, files, bucket)
      writeCoverMirror(cbz, files)
      val registered = register(cbz, files)
      val oneshotTitle = titleOf(runCatching { source.detail(comicId) }.getOrDefault(emptyMap()))
      comicMetaWriter.record(
        ComicMetaWriter.Record(
          site = sourceId,
          workId = comicId,
          volumeId = comicId,
          seq = 1,
          relPath = relPathOf(cbz),
          bytes = Files.size(cbz),
          layout = "series",
          bucket = bucket,
          workTitle = oneshotTitle,
          volumeTitle = oneshotTitle,
          pageCount = files.size,
        ),
      )
      logger.info("下载完成 source={} comic={} pages={} bytes={} -> {} ({})", sourceId, comicId, files.size, Files.size(cbz), cbz, registered)
      return Result(sourceId, comicId, chapterId, files.size, Files.size(cbz), cbz.toString(), registered)
    } finally {
      tmp.toFile().deleteRecursively()
    }
  }

  // ── 对外：系列本 ───────────────────────────────────────────
  fun fetchSeries(
    sourceId: String,
    seriesId: String,
    imgRoots: List<String> = emptyList(),
    progress: ((done: Int, failed: Int, total: Int, states: String, bytes: Long) -> Unit)? = null,
    // CUSTOM FORK 2026-12-13：系列任务按「第几章」上报，队列才能显示进度
    onChapter: ((done: Int, total: Int) -> Unit)? = null,
    isCancelled: () -> Boolean = { false },
  ): SeriesResult {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    val chapters = source.chapters(seriesId)
    if (chapters.isEmpty()) throw IllegalStateException("合集没有章节：$seriesId")

    // 系列标题用**系列页的总标题**（detail(seriesId)），不是第一章的标题：
    // 章节标题通常带汉化组/版本后缀，拿来当系列名会把系列拆花。
    val seriesTitle = titleOf(runCatching { source.detail(seriesId) }.getOrDefault(emptyMap()))
    val seriesBucket = bucketOf(seriesId, yearOf(runCatching { source.detail(seriesId) }.getOrNull()))
    val dir = Path.of(outputRoot, sourceId, "series", seriesBucket, seriesId)
    Files.createDirectories(dir)

    var total = 0L
    val written = mutableListOf<Path>()
    val failures = mutableListOf<String>()

    // 2026-12-16：系列任务的实时字节 = 已完成章节字节 + 当前章已下字节
    var bytesDone = 0L
    var chapterBytesMax = 0L
    val wrappedProgress: ((Int, Int, Int, String, Long) -> Unit)? =
      if (progress == null) {
        null
      } else {
        { d, f, t, st, chBytes ->
          if (chBytes > chapterBytesMax) chapterBytesMax = chBytes
          progress(d, f, t, st, bytesDone + chBytes)
        }
      }

    chapters.forEachIndexed { idx, ch ->
      if (isCancelled()) throw java.util.concurrent.CancellationException("已取消")
      if (comicMetaWriter.exists(sourceId, seriesId, ch.id)) {
        logger.info("章节已存在，跳过 {}/{} {}", idx + 1, chapters.size, ch.id)
        runCatching { onChapter?.invoke(idx + 1, chapters.size) }
        return@forEachIndexed
      }
      val result =
        runCatching {
          // CUSTOM FORK 2026-12-14 FIX：接口契约是 pages(comicId, chapterId)，
          // 原来传成 (ch.id, seriesId)，pica 报 400 invalid id、wnacg/jm 也会取错章节。
          val pages = source.pages(seriesId, ch.id).mapIndexed { i, u -> normalizeImageUrl(u, imgRoots, i, sourceId) }
          if (pages.isEmpty()) throw IllegalStateException("章节 ${ch.id} 没有图片")
          val tmp = Files.createTempDirectory("komga-dl-")
          try {
            val descrambler = jmDescrambler(source, ch.id)
            val proxy = if (sourceId == "jm") jmImageProxy else null
            val files = downloadPages(pages, imgRoots, tmp, proxy, descrambler, sourceId, wrappedProgress, isCancelled)
            val target = dir.resolve("${idx + 1}.cbz")
            zipInto(files, target)
            writeCoverMirror(target, files)
            register(target, files)
            comicMetaWriter.record(
              ComicMetaWriter.Record(
                site = sourceId,
                workId = seriesId,
                // 章节 id 我们下载时就知道，直接写进统一模型，多卷就有章节级键了
                volumeId = ch.id,
                seq = idx + 1,
                relPath = relPathOf(target),
                bytes = Files.size(target),
                layout = "series",
                bucket = seriesBucket,
                workTitle = seriesTitle,
                volumeTitle = ch.title.takeIf { it.isNotBlank() && !it.trim().matches(Regex("\\d+")) }
                  ?: "第 ${idx + 1} 话",
                pageCount = files.size,
              ),
            )
            target
          } finally {
            tmp.toFile().deleteRecursively()
          }
        }

      // downloadPages 的取消异常会被 runCatching 吞成 Failure，这里显式重抛
      if (isCancelled()) throw java.util.concurrent.CancellationException("已取消")
      runCatching { onChapter?.invoke(idx + 1, chapters.size) }
      if (result.isFailure) {
        val msg = "第 ${idx + 1} 章失败：${result.exceptionOrNull()?.message}"
        logger.warn(msg)
        failures.add(msg)
      } else {
        val target = result.getOrThrow()
        total += Files.size(target)
        written.add(target)
        logger.info("系列章节完成 {}/{} -> {}", idx + 1, chapters.size, target)
      }
      bytesDone += chapterBytesMax
      chapterBytesMax = 0L
    }
    return SeriesResult(sourceId, seriesId, chapters.size, total, written.map { it.toString() }, failures)
  }

  // ── 落盘后自动登记（复用 fork 的内部登记接口）───────────────
  private fun register(
    cbz: Path,
    pageFiles: List<Path>,
  ): String? =
    runCatching {
      val abs = cbz.toAbsolutePath().normalize()
      val match =
        libraryRepository
          .findAll()
          .map { Path.of(it.root.toURI()).normalize() to it }
          .filter { abs.startsWith(it.first) }
          .maxByOrNull { it.first.toString().length }
          ?: return@runCatching null
      val rel = match.first.relativize(abs).toString()
      // 队列线程没有 SecurityContext，而内部登记接口要求 ROLE_ADMIN
      val ctx = SecurityContextHolder.createEmptyContext()
      ctx.authentication =
        UsernamePasswordAuthenticationToken(
          "download-queue",
          null,
          listOf(SimpleGrantedAuthority("ROLE_ADMIN")),
        )
      SecurityContextHolder.setContext(ctx)
      val resp =
        try {
          registerBookController.register(
          org.gotson.komga.interfaces.api.rest.RegisterBookController.RegisterRequest(
            relativePath = rel,
            libraryId = match.second.id,
            trust = false,
          ),
        )
        } finally {
          SecurityContextHolder.clearContext()
        }
      logger.info("登记 {} -> {}", rel, resp.status)
      resp.bookId?.let { id ->
        runCatching {
          mediaRepository.findByIdOrNull(id)?.let { media ->
            // CUSTOM FORK: 下载时页列表是已知的（文件就在手边），直接落库并把 media 置
            // READY，新书第一次打开就不用再花 4-6 秒读 CD2 上的压缩包做分析。
            val pages =
              pageFiles.map { f ->
                org.gotson.komga.domain.model.BookPage(
                  fileName = f.fileName.toString(),
                  mediaType =
                    when (f.fileName.toString().substringAfterLast('.', "").lowercase()) {
                      "png" -> "image/png"
                      "webp" -> "image/webp"
                      "gif" -> "image/gif"
                      else -> "image/jpeg"
                    },
                  fileSize = runCatching { Files.size(f) }.getOrNull(),
                )
              }
            mediaRepository.update(
              media.copy(
                status = org.gotson.komga.domain.model.Media.Status.READY,
                pageCount = pages.size,
                pages = pages,
                mediaType = media.mediaType ?: "application/vnd.comicbook+zip",
              ),
            )
          }
        }.onFailure { logger.debug("页列表写入失败 {}: {}", id, it.message) }
      }
      // 登记只是建记录：media.status=UNKNOWN 时连封面任务都会抛 MediaNotReadyException。
      // 正确顺序是「先分析（读归档、定页数/状态）→ 再出封面」。
      // 不做「分析」：本 fork 的设计是扫描零 I/O、阅读时才分析。
      // 但下载时页数是已知的（文件数），直接写 MEDIA.PAGE_COUNT，零 I/O 就有页数；
      // 真正的尺寸/类型分析仍留给首次打开时的按需分析。
      resp.status
    }.getOrElse {
      logger.warn("登记失败 {}: {}", cbz.fileName, it.message)
      null
    }

  // ── 下载图片（带重试与退避）──────────────────────────────
  private fun downloadPages(
    pages: List<String>,
    imgRoots: List<String>,
    tmp: Path,
    proxyOverride: String? = null,
    descrambler: ((Path, String) -> Path)? = null,
    sourceId: String = "",
    progress: ((done: Int, failed: Int, total: Int, states: String, bytes: Long) -> Unit)? = null,
    isCancelled: () -> Boolean = { false },
  ): List<Path> {
    val proxy = proxyOverride ?: proxyUrl
    // wnacg / pica 走本机取图服务时，helper 请求必须**直连**（经代理会 502/超时）
    val helperPrefix =
      when {
        sourceId == "wnacg" && wnacgFetchProxy.isNotBlank() -> wnacgFetchProxy
        sourceId == "pica" && picaImageProxy.isNotBlank() -> picaImageProxy
        else -> ""
      }
    val useHelper = helperPrefix.isNotBlank()
    // CUSTOM FORK 2026-12-11: 代理列表按页轮询，一条任务即可同时占用多个节点
    val proxyPool =
      if (!useHelper && proxyOverride == null && proxiesRaw.isNotBlank()) {
        proxiesRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }.ifEmpty { listOf(proxy) }
      } else {
        listOf(proxy)
      }
    val clients = proxyPool.associateWith { httpClient(if (useHelper) "" else it) }
    // 2026-12-16：官方国际/分流1/分流2 图床只能走代理，作为直连 9 入口全失败后的兜底
    val jmFallbackClient =
      if (sourceId == "jm" && jmFallbackProxy.isNotBlank()) httpClient(jmFallbackProxy) else null
    // 2026-12-11: 页级进度（0=待下 1=完成 2=失败），节流 1s 回写数据库
    val pageStates = java.util.concurrent.atomic.AtomicIntegerArray(pages.size)
    val lastEmit = java.util.concurrent.atomic.AtomicLong(0)
    // 2026-12-16：实时字节累计（成功页的文件大小），供前端显示 MB/s
    val downloadedBytes = java.util.concurrent.atomic.AtomicLong(0)
    fun emit(force: Boolean = false) {
      val cb = progress ?: return
      val now = System.currentTimeMillis()
      if (!force && now - lastEmit.get() < 1000) return
      if (!lastEmit.compareAndSet(lastEmit.get(), now) && !force) return
      var done = 0
      var failed = 0
      val sb = StringBuilder()
      for (idx in 0 until pageStates.length()) {
        when (pageStates.get(idx)) {
          1 -> done++
          2 -> failed++
        }
        if (pageStates.get(idx) != 0) {
          if (sb.isNotEmpty()) sb.append(',')
          sb.append(idx).append(':').append(pageStates.get(idx))
        }
      }
      // 取消是协作式的：回调抛 CancellationException 时不能被吞掉，否则取消不生效
      try {
        cb(done, failed, pageStates.length(), sb.toString(), downloadedBytes.get())
      } catch (e: java.util.concurrent.CancellationException) {
        throw e
      } catch (_: Exception) {
        // 进度上报失败不影响下载
      }
    }
    // CUSTOM FORK: 按源给并发。pica 有 ~1 req/s 的 IP 限速，保持 2；
    // wnacg/jm 的图床能吃 4 路并发，页面下载快一倍（每线程成功后再 sleep 150ms 限流）。
    // 2026-12-11: 并发改成运行时可变（DownloadTuning），不再需要重启
    val cur = tuning.images.get()
    val workers = when (sourceId) {
      "wnacg" -> maxOf(cur, 1)
      "jm" -> maxOf(cur, 1)
      else -> cur
    }
    val pool = Executors.newFixedThreadPool(workers)
    try {
      val futures =
        pages.mapIndexed { i, url ->
          pool.submit(
            Callable<Path> {
              val ext = url.substringBefore('?').substringAfterLast('.').ifBlank { "jpg" }.take(5)
              val target = tmp.resolve("%04d.%s".format(i + 1, ext))
              var lastError: Exception? = null
              val maxAttempts = if (jmFallbackClient != null) 8 + jmProxyHosts.size else 8
              for (attempt in 0 until maxAttempts) {
                if (isCancelled()) throw java.util.concurrent.CancellationException("已取消")
                // CDN 会 TLS 重置 / 429：根域与子域一起轮换（单换子域不够）
                // wnacg 的图链来自网页版，host 与 verify 签名绑定，**不能换域名**。
                val jmProxyAttempt = sourceId == "jm" && jmFallbackClient != null && attempt >= 8
                val candidate =
                  if (sourceId == "wnacg") {
                    url
                  } else if (jmProxyAttempt) {
                    rotateHost(url, imgRoots, attempt - 8, "jm-proxy")
                  } else if (attempt == 0) {
                    url
                  } else {
                    rotateHost(url, imgRoots, attempt, sourceId)
                  }
                // CUSTOM FORK 2026-12-10: 图床已切 Cloudflare，JVM 的 TLS 指纹被拒
                // （Remote host terminated handshake）；改由本机取图服务用浏览器指纹代取。
                val finalUrl =
                  if (useHelper) {
                    helperPrefix + java.net.URLEncoder.encode(candidate, Charsets.UTF_8)
                  } else {
                    candidate
                  }
                try {
                  // CUSTOM FORK: 上一次失败可能留下半截文件；ofFile 不会覆盖已存在文件，
                  // 不删就会 8 次重试全部 IOException，表现为「图片 N 返回」/任务卡死。
                  runCatching { java.nio.file.Files.deleteIfExists(target) }
                  val req =
                    HttpRequest
                      .newBuilder(URI.create(finalUrl))
                      .timeout(Duration.ofSeconds(if (jmProxyAttempt) minOf(timeoutSeconds, 15L) else timeoutSeconds))
                      .header("User-Agent", UA)
                      .header("Referer", "https://www.wnacg.com/")
                      .GET()
                      .build()
                  val client =
                    if (jmProxyAttempt) jmFallbackClient!!
                    else clients.getValue(proxyPool[i % proxyPool.size])
                  val resp = client.send(req, HttpResponse.BodyHandlers.ofFile(target))
                  if (resp.statusCode() in 200..299) {
                    // 2026-12-15：webp 无编码器 → descramble 退回 PNG 时，这里拿到改好扩展名的新文件
                    val outFile = descrambler?.invoke(target, url) ?: target
                    runCatching { downloadedBytes.addAndGet(Files.size(outFile)) }
                    pageStates.set(i, 1)
                    emit()
                    Thread.sleep(300) // 站点限流敏感：成功也留间隔
                    return@Callable outFile
                  }
                  if (resp.statusCode() == 403) {
                    throw IllegalStateException("图片 $i 返回 403（需要登录/不可下载）")
                  }
                  lastError = IllegalStateException("图片 $i 返回 ${resp.statusCode()}")
                  if (resp.statusCode() == 429) Thread.sleep(2000L * (attempt + 1))
                  else Thread.sleep(300L)
                } catch (e: Exception) {
                  lastError = e
                  logger.info("img attempt {} {} -> {}: {}", attempt, finalUrl.take(80), e.javaClass.simpleName, e.message?.take(60))
                  Thread.sleep(300L)
                }
              }
              pageStates.set(i, 2)
              emit()
              throw lastError ?: IllegalStateException("图片 $i 下载失败")
            },
          )
        }
      return try {
        // 等待页面时每 200ms 检查一次取消，避免取消后还要等满挂起页面的超时
        futures.map { f ->
          val deadline = System.currentTimeMillis() + (timeoutSeconds + 30) * 1000
          var result: Path? = null
          while (result == null) {
            if (isCancelled()) {
              f.cancel(true)
              throw java.util.concurrent.CancellationException("已取消")
            }
            try {
              result = f.get(200, TimeUnit.MILLISECONDS)
            } catch (_: java.util.concurrent.TimeoutException) {
              if (System.currentTimeMillis() > deadline) {
                f.cancel(true)
                throw java.util.concurrent.TimeoutException("等待页面下载超时")
              }
            } catch (e: java.util.concurrent.ExecutionException) {
              val cause = e.cause
              if (cause is java.util.concurrent.CancellationException) throw cause
              throw (cause as? Exception ?: e)
            }
          }
          result!!
        }
      } finally {
        runCatching { emit(force = true) }
      }
    } finally {
      pool.shutdownNow()
    }
  }

  /** 把 `https://imgN.{root}/path?q` 换成另一组 root/子域（保持路径与签名不变） */
  /** 把 wnacg 图片 URL 换到可用镜像根域（保留 path 与 verify 签名）。 */
  private fun wnacgMirrorUrl(
    url: String,
    attempt: Int,
  ): String =
    runCatching {
      val uri = URI.create(url)
      val roots = listOf("wnimg1.cfd", "wnimg2.cfd", "wnimg3.cfd", "wnimg4.cfd")
      val sub = "img" + (2 + attempt % 4)
      val root = roots[(attempt / 4) % roots.size]
      val query = uri.rawQuery?.let { "?$it" } ?: ""
      "https://$sub.$root${uri.rawPath}$query"
    }.getOrDefault(url)

  private fun rotateHost(
    url: String,
    imgRoots: List<String>,
    attempt: Int,
    sourceId: String = "",
  ): String =
    runCatching {
      val uri = URI.create(url)
      val host = uri.host ?: return@runCatching url
      val root = host.substringAfter('.', "")
      val newHost =
        if (sourceId == "jm") {
          // 2026-12-16：官方站图床国内直连可用（cdn-msp*.<zzz.one|zzz.org|kiki>）
          jmHosts[attempt % jmHosts.size]
        } else if (sourceId == "jm-proxy") {
          // 国际/分流1/分流2（18comic.vip/fufi/bubu）只能走代理的分流入口
          jmProxyHosts[attempt % jmProxyHosts.size]
        } else {
          val roots = imgRoots.ifEmpty { listOf(root) }
          val newRoot = roots[attempt % roots.size]
          val newSub = listOf("img2", "img3", "img4", "img5")[attempt % 4]
          "$newSub.$newRoot"
        }
      val query = uri.rawQuery?.let { "?$it" } ?: ""
      "https://$newHost${uri.rawPath}$query"
    }.getOrDefault(url)

  private fun packOneshot(
    sourceId: String,
    comicId: String,
    files: List<Path>,
    bucket: String,
  ): Path {
    // 2026-12-17：统一格式——单本作品也落 series/<桶>/<本子id>/1.cbz，不再写 oneshots/。
    val dir = Path.of(outputRoot, sourceId, "series", bucket, comicId)
    Files.createDirectories(dir)
    val target = dir.resolve("1.cbz")
    zipInto(files, target)
    return target
  }

  private fun zipInto(
    files: List<Path>,
    target: Path,
  ) {
    // CUSTOM FORK 2026-12-10: 云盘 FUSE 对「边压边写」的小块写入极慢
    // （实测直写 ~0.3MB/s，整文件拷贝 ~600MB/s）。
    // 先压到本地 /tmp，再一次性拷到云盘，最后同目录改名。
    val local = Files.createTempFile("komga-pack-", ".cbz")
    try {
      ZipOutputStream(Files.newOutputStream(local)).use { zos ->
        files.sortedBy { it.fileName.toString() }.forEach { f ->
          val entry = ZipEntry(f.fileName.toString())
          entry.time = 0L
          zos.putNextEntry(entry)
          Files.copy(f, zos)
          zos.closeEntry()
        }
      }
      val part = target.resolveSibling("${target.fileName}.part")
      Files.copy(local, part, StandardCopyOption.REPLACE_EXISTING)
      Files.move(part, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally {
      Files.deleteIfExists(local)
    }
  }

  /**
   * 把首图写进封面镜像：{coversRoot}/{sha256(相对路径)[:16] 前2位}/{key}.{ext}
   * 与 LocalArtworkProvider 的 findMirroredBookThumbnailByPath 一致（零 I/O 浏览）。
   */
  private fun writeCoverMirror(
    cbz: Path,
    files: List<Path>,
  ) {
    val first = files.sortedBy { it.fileName.toString() }.firstOrNull() ?: return
    val ext = first.fileName.toString().substringAfterLast('.', "jpg").lowercase()
    if (ext !in setOf("jpg", "jpeg", "png", "webp")) return
    val base = Path.of(outputRoot).toAbsolutePath().normalize()
    val abs = cbz.toAbsolutePath().normalize()
    if (!abs.startsWith(base)) return
    val relative = base.relativize(abs).toString()
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(relative.toByteArray(Charsets.UTF_8))
    val hex = digest.joinToString("") { "%02x".format(it) }
    val key = hex.take(16)
    val dir = Path.of(coversRoot, key.substring(0, 2))
    Files.createDirectories(dir)
    val target = dir.resolve("$key.$ext")
    val tmp = dir.resolve("$key.$ext.part")
    Files.copy(first, tmp, StandardCopyOption.REPLACE_EXISTING)
    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
  }

  // 2026-12-16：jm 长条图解码+还原很吃内存（800×16000 的 ARGB 一张就 ~50MB），
  // 12 页并发时把 768MB 堆打满 →「jm 还原失败: Java heap space」→ 花图。限制同时还原 2 张。
  private val descrambleSem = java.util.concurrent.Semaphore(6)

  /** jm 图片乱序还原器；其它源返回 null。返回落在磁盘上的最终文件（webp 回退 PNG 时扩展名会变）。 */
  private fun jmDescrambler(
    source: DownloadSource,
    chapterId: String?,
  ): ((Path, String) -> Path)? {
    if (source !is org.gotson.komga.download.jm.JmSource) return null
    val id = chapterId ?: return null
    val scrambleId = source.scrambleIdFor(id)
    if (scrambleId <= 0L) return null
    val cid = id.toLongOrNull() ?: return null
    return { file, url ->
      var out = file
      runCatching {
        val ext = org.gotson.komga.download.jm.JmScramble.extensionOf(url)
        val stem = org.gotson.komga.download.jm.JmScramble.stemOf(url)
        val bn = org.gotson.komga.download.jm.JmScramble.blockNum(cid, stem, ext, scrambleId)
        if (bn > 0) {
          descrambleSem.acquire()
          try {
            val raw = Files.readAllBytes(file)
            val fixed = org.gotson.komga.download.jm.JmScramble.descramble(raw, bn, ext)
            if (fixed !== raw) {
              Files.write(file, fixed)
              // 2026-12-15：webp 无编码器 → descramble 输出的是 PNG 字节，扩展名跟着改，避免 .webp 里装 PNG
              val outFormat = org.gotson.komga.download.jm.JmScramble.resolveOutputFormat(ext)
              if (outFormat != ext) {
                val renamed = file.resolveSibling(file.fileName.toString().substringBeforeLast('.') + "." + outFormat)
                Files.move(file, renamed, StandardCopyOption.REPLACE_EXISTING)
                out = renamed
              }
            }
          } finally {
            descrambleSem.release()
          }
        }
      }.onFailure { logger.warn("jm 还原失败 {}: {}", url, it.message) }
      out
    }
  }

  private data class CachedCover(val bytes: ByteArray?, val expiresAt: Long)

  private val coverCache = java.util.concurrent.ConcurrentHashMap<String, CachedCover>()
  private val coverLocks = java.util.concurrent.ConcurrentHashMap<String, Any>()

  /**
   * CUSTOM FORK 2026-12-13：封面带内存缓存 + 单飞（同一本书并发只取一次）。
   *
   * 搜索页一屏 12~18 张封面，原先每次都回源站 + 逐个尝试 6 个候选域名，
   * 慢的时候一个请求占 20~60s，直接把 Tomcat 线程占满。命中缓存 0ms，未命中最多 6s。
   */
  fun fetchCoverCached(
    sourceId: String,
    comicId: String,
    imgRoots: List<String>,
  ): ByteArray? {
    val key = "$sourceId/$comicId"
    val now = System.currentTimeMillis()
    coverCache[key]?.let { if (it.expiresAt > now) return it.bytes }
    val lock = coverLocks.computeIfAbsent(key) { Any() }
    synchronized(lock) {
      val fresh = System.currentTimeMillis()
      coverCache[key]?.let { if (it.expiresAt > fresh) return it.bytes }
      val bytes = runCatching { fetchCover(sourceId, comicId, imgRoots) }.getOrNull()
      if (coverCache.size > 600) coverCache.entries.removeIf { it.value.expiresAt < fresh }
      if (coverCache.size > 800) coverCache.clear()
      coverCache[key] = CachedCover(bytes, fresh + if (bytes != null) 2 * 3600_000L else 5 * 60_000L)
      coverLocks.remove(key)
      return bytes
    }
  }

  /**
   * 封面字节（服务端代取，避免「封面池直连、正文池走代理」的不一致）。
   *
   * 顺序：
   *  1. 站点封面（wnacg 是 t4 缩略图池，路径 /data/t/...）；
   *  2. 失败则回退**正文首图**（imgN 原图池，与下载完全同一出口）。
   */
  fun fetchCover(
    sourceId: String,
    comicId: String,
    imgRoots: List<String>,
  ): ByteArray? {
    val source = sources.byId(sourceId) ?: return null
    val proxy = if (sourceId == "jm") jmImageProxy else proxyUrl
    // CUSTOM FORK 2026-12-13：wnacg 封面和正文一样走本机取图服务（直连 helper），
    // 走 mihomo 7890 时 t4.* 全部连不通（实测 000/5s），封面因此全是空白。
    val coverHelper =
      when {
        sourceId == "wnacg" && wnacgFetchProxy.isNotBlank() -> wnacgFetchProxy
        sourceId == "pica" && picaImageProxy.isNotBlank() -> picaImageProxy
        else -> ""
      }
    val coverProxy = if (coverHelper.isNotBlank()) "" else proxy
    fun grab(url: String): ByteArray? =
      getBytes(
        if (coverHelper.isNotBlank()) coverHelper + java.net.URLEncoder.encode(url, Charsets.UTF_8) else url,
        coverProxy,
        coverTimeoutSeconds,
      )

    val candidates: List<String> =
      if (source is org.gotson.komga.download.jm.JmSource) {
        source.coverUrls(comicId).mapIndexed { i, u -> normalizeImageUrl(u, imgRoots, i, "jm") }
      } else {
        buildList {
          val raw = (runCatching { source.detail(comicId) }.getOrNull()?.get("cover") as? String)
          val absolute = raw?.let { if (it.startsWith("//")) "https:$it" else it }
          // CUSTOM FORK 2026-12-13：wnacg 原域名 t4.wnacg.download 现在基本连不通（要等满超时），
          // 镜像根域 0.4~1.8s 就回图 —— 先试镜像，原域名放最后兜底。
          if (sourceId == "wnacg" && absolute != null) {
            val uri = URI.create(absolute)
            val query = uri.rawQuery?.let { "?$it" } ?: ""
            val roots = imgRoots.ifEmpty { listOf("wnimg2.cfd") }
            roots.forEach { add("https://t4.$it${uri.rawPath}$query") }
            add(absolute)
          } else {
            absolute?.let { add(it) }
          }
        }
      }
    for (url in candidates) {
      val got = runCatching { grab(url) }.getOrElse { null }
      if (got != null) return got
    }

    // 回退：正文首图（同一池/同一出口）
    runCatching {
      val first = source.pages(comicId, null).firstOrNull() ?: return null
      val url = normalizeImageUrl(first, imgRoots, 0)
      return grab(url)
    }
    return null
  }

  private fun getBytes(
    url: String,
    proxy: String,
    timeout: Long = timeoutSeconds,
  ): ByteArray? {
    val req =
      HttpRequest
        .newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(timeout))
        .header("User-Agent", UA)
        .header("Referer", "https://www.wnacg.com/")
        .GET()
        .build()
    val resp = httpClient(proxy).send(req, HttpResponse.BodyHandlers.ofByteArray())
    return if (resp.statusCode() in 200..299) resp.body() else null
  }

  /** 相对 /content 的路径（archive_file.rel_path 口径） */
  private fun relPathOf(p: Path): String =
    Path.of(outputRoot).toAbsolutePath().normalize().relativize(p.toAbsolutePath().normalize()).toString()

  /** 从详情 JSON 里递归找标题（wnacg 的字段层级不稳定） */
  private fun titleOf(map: Map<String, Any?>): String? {
    (map["title"] as? String)?.takeIf { it.isNotBlank() }?.let { return it }
    (map["name"] as? String)?.takeIf { it.isNotBlank() }?.let { return it }
    for (v in map.values) {
      if (v is Map<*, *>) {
        @Suppress("UNCHECKED_CAST")
        titleOf(v as Map<String, Any?>)?.let { return it }
      }
    }
    return null
  }

  /**
   * 归档分桶：
   *  - wnacg / jm：数字 id → 每 5 万一段（400001-450000）
   *  - pica：24 位 hex，按**年份**分桶（2016），与存量布局一致
   */
  private fun bucketOf(
    comicId: String,
    year: Int? = null,
  ): String {
    val id = comicId.toLongOrNull()
    if (id != null) {
      val start = ((id - 1) / 50_000) * 50_000 + 1
      return "%06d-%06d".format(start, start + 49_999)
    }
    return year?.toString() ?: "unknown"
  }

  private fun yearOf(detail: Map<String, Any?>?): Int? =
    (detail?.get("year") as? String)?.toIntOrNull() ?: (detail?.get("year") as? Number)?.toInt()

  private fun bucketOfComic(
    source: DownloadSource,
    comicId: String,
  ): String = bucketOf(comicId, yearOf(runCatching { source.detail(comicId) }.getOrNull()))

  private fun normalizeImageUrl(
    raw: String,
    imgRoots: List<String>,
    index: Int,
    sourceId: String = "",
  ): String {
    if (sourceId == "jm") {
      val absolute = if (raw.startsWith("//")) "https:$raw" else raw
      return runCatching {
        val uri = URI.create(absolute)
        val query = uri.rawQuery?.let { "?$it" } ?: ""
        "https://${jmHosts[index % jmHosts.size]}${uri.rawPath}$query"
      }.getOrDefault(absolute)
    }
    if (raw.startsWith("//")) {
      val rest = raw.removePrefix("//")
      val slash = rest.indexOf('/')
      if (slash > 0) {
        val host = rest.substring(0, slash)
        val path = rest.substring(slash)
        val roots =
          imgRoots.ifEmpty {
            defaultImgRootsRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }
              .ifEmpty { listOf(host.substringAfter('.')) }
          }
        val root = roots[index % roots.size]
        val subDomain = listOf("img2", "img3", "img4", "img5")[index % 4]
        return "https://$subDomain.$root$path"
      }
      return "https:$raw"
    }
    return raw
  }

  private fun httpClient(effectiveProxy: String = proxyUrl): HttpClient {
    val builder =
      HttpClient
        .newBuilder()
        // CUSTOM FORK: 部分国内 CDN 会重置 Java 的 HTTP/2/TLS1.3 握手
        // （表现为 SSLHandshakeException，而 curl 用 TLS1.2 正常）
        .version(HttpClient.Version.HTTP_1_1)
        .sslContext(tls12Context())
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
    if (effectiveProxy.isNotBlank()) {
      val uri = URI.create(effectiveProxy)
      builder.proxy(ProxySelector.of(InetSocketAddress(uri.host, if (uri.port > 0) uri.port else 80)))
    }
    return builder.build()
  }

  /** 只启用 TLSv1.2 的 SSLContext（CDN 对 Java 的 TLS1.3 握手会 RST）。 */
  private fun tls12Context(): javax.net.ssl.SSLContext =
    javax.net.ssl.SSLContext.getInstance("TLSv1.2").apply { init(null, null, null) }

  companion object {
    private const val UA =
      "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
  }
}
