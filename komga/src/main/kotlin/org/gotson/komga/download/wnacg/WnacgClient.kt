package org.gotson.komga.download.wnacg

import com.fasterxml.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * wnacg App JSON 接口（原 mangrab plugin-wnacg::client 的 Kotlin 移植）。
 *
 * 约束（逆向结论）：
 *  - 业务参数必须放 **query**，放 body 会得到 404「作品不存在」
 *  - 每次请求带 X-Token / X-Ts / X-Sign 三个头
 *  - 线路按 host 分桶限流，失败换下一个 base
 */
class WnacgClient(
  private val bases: List<String>,
  private val auth: WnacgAuth,
  private val timeoutSeconds: Long = 60,
) {
  private val http: HttpClient =
    HttpClient
      .newBuilder()
      .connectTimeout(Duration.ofSeconds(8))
      .followRedirects(HttpClient.Redirect.NORMAL)
      .build()

  private fun actOf(query: String): String =
    query.split("&").firstOrNull { it.startsWith("act=") }?.removePrefix("act=") ?: "unknown"

  /** 业务请求：POST `https://{base}/?ctl=api&{query}` + 签名头 */
  private fun signedCall(
    base: String,
    query: String,
  ): JsonNode {
    val session = auth.sessionFor(base)
    val ts = (System.currentTimeMillis() / 1000).toString()
    val sign = auth.signRequest(session.sessionKey, actOf(query), ts, session.token)

    val request =
      HttpRequest
        .newBuilder(URI.create("https://$base/?ctl=api&$query"))
        .timeout(Duration.ofSeconds(timeoutSeconds))
        .header("X-Token", session.token)
        .header("X-Ts", ts)
        .header("X-Sign", sign)
        .POST(HttpRequest.BodyPublishers.noBody())
        .build()

    val response = http.send(request, HttpResponse.BodyHandlers.ofString())
    return WnacgJson.parse(response.body())
  }

  /** 依次尝试各线路；限流/会话过期就换 base */
  fun json(query: String): JsonNode {
    val errors = mutableListOf<String>()
    for (base in bases) {
      val result = runCatching { signedCall(base, query) }
      result.onSuccess { node ->
        val code = node.path("code").asInt(-1)
        if (code == 0) return node.path("data")
        val msg = node.path("msg").asText("")
        // 2026-12-15：源站业务错误（如 403 需登录）用 502 响应，不再抛 IllegalStateException 让容器刷 ERROR 日志
        if (code == 429) {
          errors += "$base 限流：$msg"
        } else {
          throw org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.BAD_GATEWAY,
            "wnacg 返回 code=$code：$msg",
          )
        }
      }.onFailure { errors += "$base: ${it.message}" }
    }
    throw IllegalStateException("wnacg 没有可用线路：${errors.joinToString("; ")}")
  }

  fun detail(comicId: String): JsonNode = json("act=detail&aid=$comicId")

  fun pages(
    comicId: String,
    chapterId: String?,
  ): JsonNode =
    if (chapterId.isNullOrBlank()) json("act=pages&aid=$comicId")
    else json("act=pages&aid=$comicId&sid=$chapterId")

  fun chapters(seriesId: String): JsonNode = json("act=chapters&sid=$seriesId")

  /** 搜索：`act=search&kw=<urlencode>&page=N`（参数名是 kw，不是 keyword） */
  fun search(
    keyword: String,
    page: Int,
  ): JsonNode {
    val kw = java.net.URLEncoder.encode(keyword, Charsets.UTF_8)
    return json("act=search&kw=$kw&page=$page")
  }
}
