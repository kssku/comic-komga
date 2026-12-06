package org.gotson.komga.interfaces.api.rest

import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * 下载功能（Komga 原生入口）。
 *
 * CUSTOM FORK：下载能力仍由 mangrab（Rust）承担，这里只做一层「Komga 鉴权 + 原样转发」，
 * 让阅读器里能搜索源站、加入下载、看进度，而不用再打开另一个 Web 面板。
 *
 * - 路由统一在 /api/v1/download/ 下，沿用 Komga 的登录态与权限；
 * - 上游地址由 komga.download.mangrab-url 指定（同容器时就是 127.0.0.1:8080）；
 * - 请求/响应体按 JSON 原样透传，不在 Kotlin 侧重定义 mangrab 的数据结构。
 */
@RestController
@RequestMapping("/api/v1/download")
class DownloadController(
  @param:Value("\${komga.download.mangrab-url:http://127.0.0.1:8080}")
  private val mangrabUrl: String,
  @param:Value("\${komga.download.timeout-seconds:60}")
  private val timeoutSeconds: Long,
) {
  private val http: HttpClient =
    HttpClient
      .newBuilder()
      .connectTimeout(Duration.ofSeconds(5))
      .build()

  private fun proxy(
    method: String,
    path: String,
    body: String? = null,
    contentType: String = MediaType.APPLICATION_JSON_VALUE,
  ): ResponseEntity<String> {
    val builder = HttpRequest.newBuilder(URI.create("$mangrabUrl$path")).timeout(Duration.ofSeconds(timeoutSeconds))
    if (body != null) {
      builder.header("Content-Type", contentType)
    }
    builder.method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())

    val response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    val type = response.headers().firstValue("Content-Type").orElse(MediaType.APPLICATION_JSON_VALUE)
    return ResponseEntity
      .status(response.statusCode())
      .header("Content-Type", type)
      .body(response.body())
  }

  @GetMapping("/health")
  fun health(): ResponseEntity<String> = proxy("GET", "/api/health")

  @GetMapping("/sources")
  fun sources(): ResponseEntity<String> = proxy("GET", "/api/sources")

  @GetMapping("/session")
  fun session(): ResponseEntity<String> = proxy("GET", "/api/session")

  @PostMapping("/source/{sourceId}")
  fun switchSource(@PathVariable sourceId: String): ResponseEntity<String> =
    proxy("POST", "/api/config/current-source", "\"$sourceId\"")

  @PostMapping("/search")
  fun search(@RequestBody body: String): ResponseEntity<String> = proxy("POST", "/api/search", body)

  @GetMapping("/comic/{comicId}")
  fun comic(@PathVariable comicId: String): ResponseEntity<String> = proxy("GET", "/api/comic/$comicId")

  /** 加入下载：透传 mangrab 的 /download/comic（body 里带 comic_id / 章节选择等） */
  @PostMapping("/queue")
  fun queue(@RequestBody body: String): ResponseEntity<String> = proxy("POST", "/api/download/comic", body)

  @PostMapping("/queue/by-ids")
  fun queueByIds(@RequestBody body: String): ResponseEntity<String> = proxy("POST", "/api/download/by-ids", body)

  @GetMapping("/tasks")
  fun tasks(): ResponseEntity<String> = proxy("GET", "/api/download/tasks")

  @PostMapping("/tasks/{chapterId}/{action}")
  fun taskAction(
    @PathVariable chapterId: String,
    @PathVariable action: String,
  ): ResponseEntity<String> {
    if (action !in setOf("pause", "resume", "cancel")) {
      return ResponseEntity.badRequest().body("""{"error":"unsupported action"}""")
    }
    return proxy("POST", "/api/download/task/$chapterId/$action")
  }

  /** 给前端页面一次拿齐「源站 + 会话 + 任务」的机会，减少首屏请求数 */
  @GetMapping("/overview")
  fun overview(): ResponseEntity<String> {
    val sources = proxy("GET", "/api/sources").body
    val session = proxy("GET", "/api/session").body
    val tasks = proxy("GET", "/api/download/tasks").body
    val payload =
      """{"sources":$sources,"session":$session,"tasks":$tasks}"""
    return ResponseEntity.ok().header("Content-Type", MediaType.APPLICATION_JSON_VALUE).body(payload)
  }
}
