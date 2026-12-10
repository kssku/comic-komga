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
 * 布局对齐现有归档：
 *  - 单行本 `{site}/oneshots/{bucket}/{comicId}.cbz`
 *  - 系列本 `{site}/series/{bucket}/{seriesId}/{order}.cbz`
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

  @param:Value("\${komga.download.output-root:/content}")
  private val outputRoot: String,
  @param:Value("\${komga.download.covers-root:/covers}")
  private val coversRoot: String,
  // CUSTOM FORK: wnacg 图床的 TLS 指纹会拒掉 JVM 客户端，改由本机取图服务代取
  @param:Value("\${komga.download.wnacg.fetch-proxy:http://192.168.31.154:8899/fetch?u=}")
  private val wnacgFetchProxy: String = "",
  @param:Value("\${komga.download.proxy:}")
  private val proxyUrl: String,
  // jm 图片 CDN 按区域下发，非 CN 出口拿不到图；默认直连
  @param:Value("\${komga.download.jm.image-proxy:}")
  private val jmImageProxy: String = "",
  @param:Value("\${komga.download.wnacg.img-roots:qy0.ru,wnimg2.cfd,wnimg1.cfd,wnimg3.cfd,wnimg4.cfd}")
  private val defaultImgRootsRaw: String = "qy0.ru",
  @param:Value("\${komga.download.concurrency:2}")
  private val concurrency: Int,
  @param:Value("\${komga.download.timeout-seconds:60}")
  private val timeoutSeconds: Long,
) {
  private val logger = LoggerFactory.getLogger(javaClass)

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
  ): Result {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    // CUSTOM FORK: 已下载过的书直接跳过，避免重复占用带宽与重复登记。
    if (chapterId == null && comicMetaWriter.exists(sourceId, comicId, comicId)) {
      logger.info("已下载过，跳过 {} {}", sourceId, comicId)
      return Result(sourceId, comicId, null, 0, 0, null, "已存在，跳过")
    }
    val pages = source.pages(comicId, chapterId).mapIndexed { i, u -> normalizeImageUrl(u, imgRoots, i) }
    if (pages.isEmpty()) throw IllegalStateException("没有取到图片列表")

    val tmp = Files.createTempDirectory("komga-dl-")
    try {
      val descrambler = jmDescrambler(source, chapterId ?: comicId)
      val proxy = if (sourceId == "jm") jmImageProxy else null
      val files = downloadPages(pages, imgRoots, tmp, proxy, descrambler, sourceId)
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
          layout = "oneshots",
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

    chapters.forEachIndexed { idx, ch ->
      if (comicMetaWriter.exists(sourceId, seriesId, ch.id)) {
        logger.info("章节已存在，跳过 {}/{} {}", idx + 1, chapters.size, ch.id)
        return@forEachIndexed
      }
      val result =
        runCatching {
          val pages = source.pages(ch.id, seriesId).mapIndexed { i, u -> normalizeImageUrl(u, imgRoots, i) }
          if (pages.isEmpty()) throw IllegalStateException("章节 ${ch.id} 没有图片")
          val tmp = Files.createTempDirectory("komga-dl-")
          try {
            val descrambler = jmDescrambler(source, ch.id)
            val proxy = if (sourceId == "jm") jmImageProxy else null
            val files = downloadPages(pages, imgRoots, tmp, proxy, descrambler, sourceId)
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
    descrambler: ((Path, String) -> Unit)? = null,
    sourceId: String = "",
  ): List<Path> {
    val proxy = proxyOverride ?: proxyUrl
    // wnacg 走本机取图服务时，helper 请求必须**直连**（经代理会 502/超时）
    val useHelper = sourceId == "wnacg" && wnacgFetchProxy.isNotBlank()
    val client = httpClient(if (useHelper) "" else proxy)
    // CUSTOM FORK: 按源给并发。pica 有 ~1 req/s 的 IP 限速，保持 2；
    // wnacg/jm 的图床能吃 4 路并发，页面下载快一倍（每线程成功后再 sleep 150ms 限流）。
    val workers = when (sourceId) {
      "wnacg" -> maxOf(concurrency, 10)
      "jm" -> maxOf(concurrency, 6)
      else -> concurrency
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
              for (attempt in 0 until 8) {
                // CDN 会 TLS 重置 / 429：根域与子域一起轮换（单换子域不够）
                // wnacg 的图链来自网页版，host 与 verify 签名绑定，**不能换域名**。
                val candidate =
                  if (sourceId == "wnacg") {
                    url
                  } else if (attempt == 0) {
                    url
                  } else {
                    rotateHost(url, imgRoots, attempt)
                  }
                // CUSTOM FORK 2026-12-10: 图床已切 Cloudflare，JVM 的 TLS 指纹被拒
                // （Remote host terminated handshake）；改由本机取图服务用浏览器指纹代取。
                val finalUrl =
                  if (useHelper) {
                    wnacgFetchProxy + java.net.URLEncoder.encode(candidate, Charsets.UTF_8)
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
                      .timeout(Duration.ofSeconds(timeoutSeconds))
                      .header("User-Agent", UA)
                      .header("Referer", "https://www.wnacg.com/")
                      .GET()
                      .build()
                  val resp = client.send(req, HttpResponse.BodyHandlers.ofFile(target))
                  if (resp.statusCode() in 200..299) {
                    descrambler?.let { it(target, url) }
                    Thread.sleep(150) // 站点限流敏感：成功也留一点间隔
                    return@Callable target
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
              throw lastError ?: IllegalStateException("图片 $i 下载失败")
            },
          )
        }
      return futures.map { it.get(timeoutSeconds + 30, TimeUnit.SECONDS) }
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
  ): String =
    runCatching {
      val uri = URI.create(url)
      val host = uri.host ?: return@runCatching url
      val root = host.substringAfter('.', "")
      val roots = imgRoots.ifEmpty { listOf(root) }
      val newRoot = roots[attempt % roots.size]
      val newSub = listOf("img2", "img3", "img4", "img5")[attempt % 4]
      val query = uri.rawQuery?.let { "?$it" } ?: ""
      "https://$newSub.$newRoot${uri.rawPath}$query"
    }.getOrDefault(url)

  private fun packOneshot(
    sourceId: String,
    comicId: String,
    files: List<Path>,
    bucket: String,
  ): Path {
    val dir = Path.of(outputRoot, sourceId, "oneshots", bucket)
    Files.createDirectories(dir)
    val target = dir.resolve("$comicId.cbz")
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

  /** jm 图片乱序还原器；其它源返回 null。 */
  private fun jmDescrambler(
    source: DownloadSource,
    chapterId: String?,
  ): ((Path, String) -> Unit)? {
    if (source !is org.gotson.komga.download.jm.JmSource) return null
    val scrambleId = source.lastScrambleId()
    if (scrambleId <= 0L) return null
    val cid = chapterId?.toLongOrNull() ?: return null
    return { file, url ->
      runCatching {
        val ext = org.gotson.komga.download.jm.JmScramble.extensionOf(url)
        val stem = org.gotson.komga.download.jm.JmScramble.stemOf(url)
        val bn = org.gotson.komga.download.jm.JmScramble.blockNum(cid, stem, ext, scrambleId)
        if (bn > 0) {
          val raw = Files.readAllBytes(file)
          val fixed = org.gotson.komga.download.jm.JmScramble.descramble(raw, bn, ext)
          if (fixed !== raw) Files.write(file, fixed)
        }
      }.onFailure { logger.warn("jm 还原失败 {}: {}", url, it.message) }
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

    val candidates: List<String> =
      if (source is org.gotson.komga.download.jm.JmSource) {
        source.coverUrls(comicId)
      } else {
        buildList {
          val raw = (runCatching { source.detail(comicId) }.getOrNull()?.get("cover") as? String)
          val absolute = raw?.let { if (it.startsWith("//")) "https:$it" else it }
          absolute?.let { add(it) }
          // wnacg 的封面在 t4.{根域} 上：原域名不可达时，换到国内可用的 wnimg*.cfd 族
          if (sourceId == "wnacg" && absolute != null) {
            val uri = URI.create(absolute)
            val query = uri.rawQuery?.let { "?$it" } ?: ""
            val roots = imgRoots.ifEmpty { listOf("wnimg2.cfd") }
            roots.forEach { add("https://t4.$it${uri.rawPath}$query") }
          }
        }
      }
    for (url in candidates) {
      val got = runCatching { getBytes(url, proxy) }.getOrElse { null }
      if (got != null) return got
    }

    // 回退：正文首图（同一池/同一出口）
    runCatching {
      val first = source.pages(comicId, null).firstOrNull() ?: return null
      val url = normalizeImageUrl(first, imgRoots, 0)
      return getBytes(url, proxy)
    }
    return null
  }

  private fun getBytes(
    url: String,
    proxy: String,
  ): ByteArray? {
    val req =
      HttpRequest
        .newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(timeoutSeconds))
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
  ): String {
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
