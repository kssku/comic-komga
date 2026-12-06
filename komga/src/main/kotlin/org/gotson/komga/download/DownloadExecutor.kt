package org.gotson.komga.download

import org.slf4j.LoggerFactory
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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 下载执行器：取图片 → 临时目录 → CBZ → 落盘（M2）。
 *
 * 布局对齐现有归档：`{site}/oneshots/{bucket}/{comicId}.cbz`，
 * bucket 按 comic id 每 5 万一段（如 250001-300000）。
 *
 * 网络：wnacg 的图片 CDN 必须走代理（国内直连被重置），代理地址来自
 * `komga.download.proxy`（形如 http://192.168.31.125:7890，空则不使用）。
 */
@Service
class DownloadExecutor(
  private val sources: DownloadSources,
  @param:Value("\${komga.download.output-root:/tmp/komga-downloads}")
  private val outputRoot: String,
  @param:Value("\${komga.download.proxy:}")
  private val proxyUrl: String,
  @param:Value("\${komga.download.concurrency:4}")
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
    val path: String,
  )

  private fun httpClient(): HttpClient {
    val builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL)
    if (proxyUrl.isNotBlank()) {
      val uri = URI.create(proxyUrl)
      builder.proxy(ProxySelector.of(InetSocketAddress(uri.host, if (uri.port > 0) uri.port else 80)))
    }
    return builder.build()
  }

  private fun normalizeImageUrl(
    raw: String,
    imgRoots: List<String>,
    index: Int,
  ): String {
    // 站点给的是 //img5.wnacg.download/... —— host 里的根域在轮换，必须换成本地可用根域
    if (raw.startsWith("//")) {
      val rest = raw.removePrefix("//")
      val slash = rest.indexOf('/')
      if (slash > 0) {
        val host = rest.substring(0, slash)
        val path = rest.substring(slash)
        val sub = host.substringBefore('.')
        val roots = imgRoots.ifEmpty { listOf(host.substringAfter('.')) }
        val root = roots[index % roots.size]
        val subPool = listOf("img2", "img3", "img4", "img5")
        val subDomain = subPool[index % subPool.size]
        return "https://$subDomain.$root$path"
      }
      return "https:$raw"
    }
    return raw
  }

  fun fetch(
    sourceId: String,
    comicId: String,
    chapterId: String?,
    imgRoots: List<String> = emptyList(),
  ): Result {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    val pages = source.pages(comicId, chapterId).mapIndexed { i, u -> normalizeImageUrl(u, imgRoots, i) }
    if (pages.isEmpty()) throw IllegalStateException("没有取到图片列表")

    val tmp = Files.createTempDirectory("komga-dl-")
    val client = httpClient()
    val pool = Executors.newFixedThreadPool(concurrency)
    try {
      val futures =
        pages.mapIndexed { i, url ->
          pool.submit(java.util.concurrent.Callable<Path> {
            val ext = url.substringBefore('?').substringAfterLast('.').ifBlank { "jpg" }.take(5)
            val target = tmp.resolve("%04d.%s".format(i + 1, ext))
            val req =
              HttpRequest
                .newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .header("User-Agent", UA)
                .header("Referer", "https://www.wnacg.com/")
                .GET()
                .build()
            val resp = client.send(req, HttpResponse.BodyHandlers.ofFile(target))
            if (resp.statusCode() !in 200..299) throw IllegalStateException("图片 $i 返回 ${resp.statusCode()}: $url")
            target
          })
        }
      val files: List<Path> = futures.map { it.get(timeoutSeconds + 30, TimeUnit.SECONDS) }
      val cbz = packCbz(sourceId, comicId, files)
      val bytes = Files.size(cbz)
      logger.info("下载完成 source={} comic={} pages={} bytes={} -> {}", sourceId, comicId, files.size, bytes, cbz)
      return Result(sourceId, comicId, chapterId, files.size, bytes, cbz.toString())
    } finally {
      pool.shutdownNow()
      tmp.toFile().deleteRecursively()
    }
  }

  private fun packCbz(
    sourceId: String,
    comicId: String,
    files: List<Path>,
  ): Path {
    val id = comicId.toLongOrNull() ?: throw IllegalArgumentException("comicId 不是数字：$comicId")
    val bucketStart = ((id - 1) / 50_000) * 50_000 + 1
    val bucket = "%06d-%06d".format(bucketStart, bucketStart + 49_999)
    val dir = Path.of(outputRoot, sourceId, "oneshots", bucket)
    Files.createDirectories(dir)
    val target = dir.resolve("$comicId.cbz")
    val tmp = dir.resolve("$comicId.cbz.part")

    ZipOutputStream(Files.newOutputStream(tmp)).use { zos ->
      files.sortedBy { it.fileName.toString() }.forEach { f ->
        val entry = ZipEntry(f.fileName.toString())
        entry.time = 0L
        zos.putNextEntry(entry)
        Files.copy(f, zos)
        zos.closeEntry()
      }
    }
    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    return target
  }

  companion object {
    private const val UA =
      "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
  }
}
