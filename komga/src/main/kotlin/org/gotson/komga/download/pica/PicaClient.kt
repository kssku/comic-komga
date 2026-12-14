package org.gotson.komga.download.pica

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.net.InetSocketAddress
import java.net.ProxySelector
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.SecureRandom
import java.time.Duration
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 哔咔（pica）客户端。
 *
 * 签名（见 pica-api-reverse/docs/CRYPTO.md）：
 *   `sig = hex(HMAC-SHA256(DIGEST_KEY, lower(path?query + ts + nonce + METHOD + API_KEY)))`
 *
 * 注意：签名错时服务端仍回 200 但**没有 data**，必须校验 data 存在。
 */
@Component
class PicaClient(
  @param:Value("\${komga.download.pica.api-base:https://picaapi.picacomic.com}")
  private val apiBase: String = "https://picaapi.picacomic.com",
  // CUSTOM FORK 2026-12-14：pica 必须**直连**。
  // 走全局代理（mihomo）时，代理端自己解析 picaapi，解析结果是被污染的 IP，
  // 表现为 `Remote host terminated the handshake`；直连 + /etc/hosts 钉 DoH 真 IP 才通。
  @param:Value("\${komga.download.pica.proxy:}")
  private val proxyUrl: String = "",
  @param:Value("\${komga.download.timeout-seconds:30}")
  private val timeoutSeconds: Long = 30,
  // CUSTOM FORK 2026-12-14：pica 走本机 helper（curl + DoH 钉 IP）。
  // JVM 的 TLS 指纹会被 Cloudflare 的 pica 边缘回 handshake_failure，代理又解析到被污染的 IP；
  // helper 用 curl 直连真 IP，实测稳定。留空则直连。
  @param:Value("\${komga.download.pica.helper:}")
  private val helper: String = "",
  @param:Value("\${komga.download.pica.username:}")
  private val username: String = "",
  @param:Value("\${komga.download.pica.password:}")
  private val password: String = "",
) {
  private val logger = LoggerFactory.getLogger(javaClass)

  init {
    logger.info("pica client init: helper='{}' proxy='{}' apiBase='{}'", helper, proxyUrl, apiBase)
  }
  private val mapper = ObjectMapper()
  private val random = SecureRandom()

  @Volatile
  private var authToken: String? = null

  fun get(
    path: String,
    query: Map<String, String> = emptyMap(),
  ): JsonNode = call("GET", path, query, null)

  fun post(
    path: String,
    query: Map<String, String> = emptyMap(),
    body: Map<String, Any?> = emptyMap(),
  ): JsonNode = call("POST", path, query, body)

  private fun call(
    method: String,
    path: String,
    query: Map<String, String>,
    body: Map<String, Any?>?,
  ): JsonNode {
    val ts = (System.currentTimeMillis() / 1000).toString()
    val nonce = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
    // 签名用的是**不带前导斜杠**的 path（pica-api-reverse 的自检向量即此形态），
    // 带斜杠会签名不符 → 服务端仍回 200 但没有 data。
    val barePath = path.removePrefix("/")
    val pathWithQuery =
      if (query.isEmpty()) barePath else "$barePath?" + query.entries.joinToString("&") { "${it.key}=${it.value}" }
    val sig = sign(pathWithQuery, ts, nonce, method)
    val url = apiBase.trimEnd('/') + "/" + pathWithQuery

    val headers = linkedMapOf(
      "api-key" to API_KEY,
      "accept" to "application/vnd.picacomic.com.v1+json",
      "app-channel" to "1",
      "time" to ts,
      "nonce" to nonce,
      "signature" to sig,
      "app-version" to "2.3.1.20241111",
      "app-build-version" to "20250144",
      "app-uuid" to DEVICE_UUID,
      "app-platform" to "android",
      "image-quality" to "original",
      "User-Agent" to "okhttp/3.8.1",
    )
    authToken?.let { headers["authorization"] = it }
    val bodyJson = body?.let { mapper.writeValueAsString(it) }
    if (bodyJson != null) headers["Content-Type"] = "application/json; charset=UTF-8"

    var (status, text) = sendOnce(method, pathWithQuery, url, headers, bodyJson)
    if (status == 401 && username.isNotBlank() && path != "/auth/sign-in") {
      // token 过期：重登一次再重试
      authToken = null
      login()
      headers["authorization"] = authToken ?: ""
      val again = sendOnce(method, pathWithQuery, url, headers, bodyJson)
      status = again.first
      text = again.second
    }
    val cleaned = text.removePrefix("\uFEFF")
    val root =
      runCatching { mapper.readTree(cleaned) }.getOrElse {
        throw IllegalStateException("pica 返回非 JSON（HTTP $status）：${cleaned.take(120)}")
      }
    val code = root.path("code").asInt(-1)
    if (code != 200 || root.path("data").isMissingNode || root.path("data").isNull) {
      throw IllegalStateException("pica 业务码 $code：${root.path("message").asText("")}")
    }
    return root.path("data")
  }

  /** 两种传输：走本机 helper（curl 直连真 IP），或直接打 pica。 */
  private fun sendOnce(
    method: String,
    pathWithQuery: String,
    url: String,
    headers: Map<String, String>,
    bodyJson: String?,
  ): Pair<Int, String> {
    if (helper.isNotBlank()) {
      val payload = mapper.createObjectNode()
      payload.put("method", method)
      payload.put("path", "/$pathWithQuery")
      val h = payload.putObject("headers")
      headers.forEach { (k, v) -> h.put(k, v) }
      bodyJson?.let { payload.put("body", it) }
      val req =
        HttpRequest
          .newBuilder(URI.create(helper))
          .timeout(Duration.ofSeconds(timeoutSeconds + 10))
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload)))
          .build()
      val resp = httpClient().send(req, HttpResponse.BodyHandlers.ofString())
      val node = mapper.readTree(resp.body())
      return node.path("status").asInt(0) to node.path("body").asText("")
    }
    val builder =
      HttpRequest
        .newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(timeoutSeconds))
    headers.forEach { (k, v) -> builder.header(k, v) }
    if (bodyJson != null) {
      builder.method(method, HttpRequest.BodyPublishers.ofString(bodyJson))
    } else {
      builder.method(method, HttpRequest.BodyPublishers.noBody())
    }
    val resp = httpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString())
    return resp.statusCode() to resp.body()
  }

  fun login() {
    require(username.isNotBlank()) { "pica 未配置账号" }
    val ts = (System.currentTimeMillis() / 1000).toString()
    val nonce = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
    val path = "auth/sign-in"
    val sig = sign(path, ts, nonce, "POST")
    val payload = mapper.writeValueAsString(mapOf("email" to username, "password" to password))
    val headers = linkedMapOf(
      "api-key" to API_KEY,
      "accept" to "application/vnd.picacomic.com.v1+json",
      "app-channel" to "1",
      "time" to ts,
      "nonce" to nonce,
      "signature" to sig,
      "app-version" to "2.3.1.20241111",
      "app-build-version" to "20250144",
      "app-uuid" to DEVICE_UUID,
      "app-platform" to "android",
      "image-quality" to "original",
      "User-Agent" to "okhttp/3.8.1",
      "Content-Type" to "application/json; charset=UTF-8",
    )
    // 登录也必须走 sendOnce：直连会被 Cloudflare 回 handshake_failure（见 helper 注释）
    val (status, text) = sendOnce("POST", path, "${apiBase.trimEnd('/')}/$path", headers, payload)
    val root = mapper.readTree(text.removePrefix("\uFEFF"))
    if (root.path("code").asInt() != 200) {
      throw IllegalStateException("pica 登录失败（HTTP $status）：${root.path("message").asText("")}")
    }
    authToken = root.path("data").path("token").asText().takeIf { it.isNotBlank() }
      ?: throw IllegalStateException("pica 登录未返回 token")
  }

  private fun sign(
    pathWithQuery: String,
    ts: String,
    nonce: String,
    method: String,
  ): String {
    val msg = (pathWithQuery + ts + nonce + method + API_KEY).lowercase()
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(DIGEST_KEY.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    return mac.doFinal(msg.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
  }

  // CUSTOM FORK: 客户端复用。原来每个请求都 new 一个，经代理时每次都重新
  // TCP CONNECT + TLS 握手（实测 pica detail 单次 6-9s，直连 API 只要 0.66s）。
  private val cachedClient: HttpClient by lazy { buildClient() }

  private fun httpClient(): HttpClient = cachedClient

  private fun buildClient(): HttpClient {
    val builder =
      HttpClient
        .newBuilder()
        // CUSTOM FORK 2026-12-14：Cloudflare 的 pica 边缘对 ALPN=h2 的 Java 客户端
        // 回 handshake_failure；钉 IP 后用 HTTP/1.1 就能过（实测裸 SSLSocket 握手正常）。
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
    if (proxyUrl.isNotBlank()) {
      val uri = URI.create(proxyUrl)
      builder.proxy(ProxySelector.of(InetSocketAddress(uri.host, if (uri.port > 0) uri.port else 80)))
    }
    return builder.build()
  }

  companion object {
    private const val API_KEY = "C69BAF41DA5ABD1FFEDC6D2FEA56B"
    private const val DIGEST_KEY = "~d}\$Q7\$eIni=V)9\\RK/P.RM4;9[7|@/CA}b~OW!3?EV`:<>M7pddUBL5n|0/*Cn"
    private const val DEVICE_UUID = "komga-downloader-pica-0001"

    /** 图片 URL：`{fileServer}/static/{path}`，fileServer 缺失时用默认图床。 */
    fun imageUrl(
      fileServer: String?,
      path: String?,
    ): String? {
      if (path.isNullOrBlank()) return null
      val server = fileServer?.takeIf { it.isNotBlank() } ?: "https://storage1.picacomic.com"
      return "${server.trimEnd('/')}/static/${path.trimStart('/')}"
    }
  }
}
