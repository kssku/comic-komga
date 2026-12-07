package org.gotson.komga.download.jm

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.net.InetSocketAddress
import java.net.ProxySelector
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 禁漫（jm）客户端。
 *
 * 协议要点（见 jm-api-reverse/docs/API.md）：
 *  - `token = md5(ts + "185Hcomic3PAPP7R")`，`tokenparam = "{ts},2.1.14"`
 *  - 响应 `{"code":200,"data":"<base64>"}`，data 用 **AES-256-ECB** 解密，
 *    密钥 = `md5(ts + "185Hcomic3PAPP7R")` 的 32 个 ASCII 字节
 *  - 域名会轮换：按候选列表逐个试，成功即记住
 */
@Component
class JmClient(
  @param:Value("\${komga.download.jm.api-bases:www.cdnutc.club,www.cdnutc.cc,www.cdngwc.net,www.cdngwc.club}")
  private val apiBases: String = "www.cdnutc.club",
  // jm 对非 CN 出口不给图片清单：默认**直连**，可单独配置
  @param:Value("\${komga.download.jm.proxy:}")
  private val proxyUrl: String = "",
  @param:Value("\${komga.download.timeout-seconds:30}")
  private val timeoutSeconds: Long = 30,
  @param:Value("\${komga.download.jm.username:}")
  private val username: String = "",
  @param:Value("\${komga.download.jm.password:}")
  private val password: String = "",
) {
  private val logger = LoggerFactory.getLogger(javaClass)
  private val mapper = ObjectMapper()
  private val domains: List<String> = apiBases.split(",").map { it.trim() }.filter { it.isNotBlank() }

  @Volatile
  private var current: String = domains.firstOrNull() ?: ""

  @Volatile
  private var jwtToken: String? = null

  @Volatile
  private var avsCookie: String? = null

  /** 返回解密后的 JSON 节点；失败抛异常。 */
  fun get(
    path: String,
    query: Map<String, String> = emptyMap(),
  ): JsonNode {
    // 匿名也能查元数据，但图片列表会返回 0 张；有账号就先登录
    if (username.isNotBlank() && jwtToken == null && path != "/login") {
      runCatching { login() }.onFailure { logger.warn("jm 登录失败: {}", it.message) }
    }
    val ts = System.currentTimeMillis() / 1000
    val token = md5("$ts$SECRET")
    val q =
      (query + mapOf("lang" to "CN"))
        .entries
        .joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, Charsets.UTF_8)}" }

    var lastError: Exception? = null
    val order = listOfNotNull(current.takeIf { it.isNotBlank() }) + domains.filter { it != current }
    for (domain in order) {
      try {
        val req =
          HttpRequest
            .newBuilder(URI.create("https://$domain$path?$q"))
            .timeout(Duration.ofSeconds(timeoutSeconds))
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .header("token", token)
            .header("tokenparam", "$ts,$APP_VERSION")
            .apply {
              jwtToken?.let { header("Authorization", "Bearer $it") }
              avsCookie?.let { header("Cookie", "AVS=$it") }
            }
            .GET()
            .build()
        val resp = httpClient().send(req, HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() == 401 && username.isNotBlank() && jwtToken == null) {
          runCatching { login() }.onFailure { logger.warn("jm 登录失败: {}", it.message) }
          lastError = IllegalStateException("需要登录（已尝试）")
          continue
        }
        if (resp.statusCode() == 403) {
          lastError = IllegalStateException("$domain 返回 ${resp.statusCode()}")
          continue
        }
        if (resp.statusCode() !in 200..299) {
          lastError = IllegalStateException("$domain 返回 ${resp.statusCode()}")
          continue
        }
        val body = resp.body().removePrefix("\uFEFF")
        val root = mapper.readTree(body)
        if (root.path("code").asInt(-1) != 200) {
          lastError = IllegalStateException("jm 业务码 ${root.path("code").asInt()}：${root.path("errorMsg").asText("")}")
          continue
        }
        current = domain
        val data = root.path("data")
        return if (data.isTextual) {
          mapper.readTree(decrypt(ts, data.asText()))
        } else {
          data
        }
      } catch (e: Exception) {
        lastError = e
        logger.debug("jm 请求失败 {} {}: {}", domain, path, e.message)
      }
    }
    throw lastError ?: IllegalStateException("jm 没有可用域名")
  }

  /** 账号登录：POST /login（form），成功后缓存 jwttoken 与 AVS cookie。 */
  @Synchronized
  fun login() {
    require(username.isNotBlank()) { "jm 未配置账号" }
    val domain = current.ifBlank { domains.first() }
    val ts = System.currentTimeMillis() / 1000
    val token = md5("$ts$SECRET")
    val form = "username=${URLEncoder.encode(username, Charsets.UTF_8)}&password=${URLEncoder.encode(password, Charsets.UTF_8)}"
    val req =
      HttpRequest
        .newBuilder(URI.create("https://$domain/login"))
        .timeout(Duration.ofSeconds(timeoutSeconds))
        .header("User-Agent", UA)
        .header("Accept", "application/json")
        .header("Content-Type", "application/x-www-form-urlencoded")
        .header("token", token)
        .header("tokenparam", "$ts,$APP_VERSION")
        .POST(HttpRequest.BodyPublishers.ofString(form))
        .build()
    val resp = httpClient().send(req, HttpResponse.BodyHandlers.ofString())
    val root = mapper.readTree(resp.body().removePrefix("\uFEFF"))
    if (root.path("code").asInt() != 200) {
      throw IllegalStateException("jm 登录失败：${root.path("errorMsg").asText("")}")
    }
    val dataNode = root.path("data")
    val data = if (dataNode.isTextual) mapper.readTree(decrypt(ts, dataNode.asText())) else dataNode
    val jwt = data.path("jwttoken").asText("")
    val avs = data.path("memberInfo").path("s").asText("")
    if (jwt.isBlank()) throw IllegalStateException("jm 登录未返回 jwttoken")
    jwtToken = jwt
    avsCookie = avs.takeIf { it.isNotBlank() }
    logger.info("jm 登录成功（token 长度 {}）", jwt.length)
  }

  /** AES-256-ECB/PKCS5，密钥 = md5(ts+secret) 的 ASCII 字节。 */
  private fun decrypt(
    ts: Long,
    base64: String,
  ): String {
    val key = md5("$ts$SECRET").toByteArray(Charsets.US_ASCII)
    val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
    val plain = cipher.doFinal(Base64.getDecoder().decode(base64))
    return String(plain, Charsets.UTF_8)
  }

  private fun md5(s: String): String =
    MessageDigest
      .getInstance("MD5")
      .digest(s.toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) }

  // CUSTOM FORK: 客户端复用。原来每个请求都 new 一个，经代理时每次都重新
  // TCP CONNECT + TLS 握手（实测 pica detail 单次 6-9s，直连 API 只要 0.66s）。
  private val cachedClient: HttpClient by lazy { buildClient() }

  private fun httpClient(): HttpClient = cachedClient

  private fun buildClient(): HttpClient {
    val builder =
      HttpClient
        .newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
    if (proxyUrl.isNotBlank()) {
      val uri = URI.create(proxyUrl)
      builder.proxy(ProxySelector.of(InetSocketAddress(uri.host, if (uri.port > 0) uri.port else 80)))
    }
    return builder.build()
  }

  companion object {
    private const val SECRET = "185Hcomic3PAPP7R"
    private const val APP_VERSION = "2.1.14"
    private const val UA =
      "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
  }
}
