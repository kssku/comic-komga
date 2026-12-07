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
  @param:Value("\${komga.download.proxy:}")
  private val proxyUrl: String = "",
  @param:Value("\${komga.download.timeout-seconds:30}")
  private val timeoutSeconds: Long = 30,
) {
  private val logger = LoggerFactory.getLogger(javaClass)
  private val mapper = ObjectMapper()
  private val domains: List<String> = apiBases.split(",").map { it.trim() }.filter { it.isNotBlank() }

  @Volatile
  private var current: String = domains.firstOrNull() ?: ""

  /** 返回解密后的 JSON 节点；失败抛异常。 */
  fun get(
    path: String,
    query: Map<String, String> = emptyMap(),
  ): JsonNode {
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
            .GET()
            .build()
        val resp = httpClient().send(req, HttpResponse.BodyHandlers.ofString())
        if (resp.statusCode() == 403 || resp.statusCode() == 401) {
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

  private fun httpClient(): HttpClient {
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
