package org.gotson.komga.download.wnacg

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * wnacg App 接口的鉴权（从 mangrab 的 auth.rs 原样移植）。
 *
 * 两级 HMAC：
 *  - 握手：`sign = HMAC-SHA256(APP_KEY, "device|ts|nonce")`，POST form body
 *  - 业务：`X-Sign = HMAC-SHA256(session_key, "act|ts|token")`，参数必须放 query
 *
 * token 与线路绑定，换 base 必须重握手；会话缓存在内存里，过期（2h）自动重握。
 */
class WnacgAuth(
  private val appKey: String = DEFAULT_APP_KEY,
  private val deviceId: String = "komga-downloader-" + Integer.toHexString((System.nanoTime() xor 0x5DEECE66DL).toInt()),
  private val timeoutSeconds: Long = 30,
) {
  data class Session(
    val base: String,
    val token: String,
    val sessionKey: String,
    val expiresAtMillis: Long,
  )

  private val http: HttpClient =
    HttpClient
      .newBuilder()
      .connectTimeout(Duration.ofSeconds(8))
      .build()

  @Volatile
  private var cached: Session? = null

  private fun hmac(
    key: ByteArray,
    data: String,
  ): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return mac.doFinal(data.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
  }

  fun signHandshake(
    device: String,
    ts: String,
    nonce: String,
  ): String = hmac(appKey.toByteArray(Charsets.UTF_8), "$device|$ts|$nonce")

  fun signRequest(
    sessionKey: String,
    act: String,
    ts: String,
    token: String,
  ): String = hmac(sessionKey.toByteArray(Charsets.UTF_8), "$act|$ts|$token")

  fun sessionFor(base: String): Session {
    cached?.let { if (it.base == base && it.expiresAtMillis > System.currentTimeMillis() + 60_000) return it }
    val session = handshake(base)
    cached = session
    return session
  }

  private fun handshake(base: String): Session {
    val ts = (System.currentTimeMillis() / 1000).toString()
    val nonce = (1000000000L + (Math.random() * 8999999999L).toLong()).toString()
    val sign = signHandshake(deviceId, ts, nonce)
    val body = "device=$deviceId&ts=$ts&nonce=$nonce&sign=$sign"

    val request =
      HttpRequest
        .newBuilder(URI.create("https://$base/?ctl=api&act=handshake"))
        .timeout(Duration.ofSeconds(timeoutSeconds))
        .header("Content-Type", "application/x-www-form-urlencoded")
        .POST(HttpRequest.BodyPublishers.ofString(body))
        .build()

    val response = http.send(request, HttpResponse.BodyHandlers.ofString())
    val json = WnacgJson.parse(response.body())
    val code = json.path("code").asInt(-1)
    if (code != 0) throw IllegalStateException("wnacg 握手失败($base): ${json.path("msg").asText("code=$code")}")

    val data = json.path("data")
    val token = data.path("token").asText()
    val sessionKey = data.path("session_key").asText(data.path("sessionKey").asText())
    val expires = data.path("expires").asLong(7200)
    if (token.isBlank() || sessionKey.isBlank()) throw IllegalStateException("wnacg 握手响应缺 token/session_key")
    return Session(base, token, sessionKey, System.currentTimeMillis() + expires * 1000)
  }

  companion object {
    /** 从 APK bundle 取出的固定密钥（mangrab constants 同源） */
    const val DEFAULT_APP_KEY = "wnacg_b7e2f9a1c83d6045e9f2a7c4b8d13e60"
  }
}
