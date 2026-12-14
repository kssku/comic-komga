package org.gotson.komga.download

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * CUSTOM FORK 2026-12-12：CloudDrive2 的 gRPC-web 客户端。
 *
 * CD2 没有 REST API，只有 protobuf-over-HTTP（gRPC-web）：
 *   POST /clouddrive.CloudDriveFileSrv/<Method>
 *   Authorization: Bearer <api_tokens.json 里的 token>
 *   body: [0x00][4字节长度][protobuf]
 *
 * 这里只实现 fork 需要的最小集合：
 *  - 上传队列概览（数量/字节/速度/明细）
 *  - 暂停 / 恢复全部上传（115 故障时自动刹车由 mx 上的 uploader 调用）
 *  - 读取 / 修改云 API 配置（上传线程）
 */
@Service
class Cd2Client(
  @param:Value("\${komga.download.cd2.base-url:http://127.0.0.1:19798}")
  private val baseUrl: String,
  @param:Value("\${komga.download.cd2.token-file:/data/cd2/api_tokens.json}")
  private val tokenFile: String,
) {
  private val logger = LoggerFactory.getLogger(javaClass)
  private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

  data class UploadFile(
    val key: String,
    val size: Long,
    val transferred: Long,
    val status: String,
    val error: String?,
  )

  data class UploadSummary(
    val count: Int,
    val totalCount: Int,
    val totalBytes: Long,
    val finishedBytes: Long,
    val bytesPerSecond: Double,
    val files: List<UploadFile>,
  )

  data class CloudConfig(
    val cloudName: String,
    val userName: String,
    val maxUploadThreads: Int?,
    val maxDownloadThreads: Int?,
  )

  fun uploadSummary(pageSize: Int = 20): UploadSummary {
    val body = fieldVarint(1, 1) + fieldVarint(2, pageSize.toLong()) + fieldVarint(3, 1)
    val raw = call("GetUploadFileList", body)
    var totalCount = 0
    var totalBytes = 0L
    var finished = 0L
    var speed = 0.0
    val files = mutableListOf<UploadFile>()
    parse(raw).forEach { (f, w, v) ->
      when {
        f == 1 && w == 0 -> totalCount = (v as Long).toInt()
        f == 3 && w == 1 -> speed = Double.fromBits(v as Long)
        f == 4 && w == 0 -> totalBytes = v as Long
        f == 5 && w == 0 -> finished = v as Long
        f == 2 && w == 2 -> files.add(parseUploadFile(v as ByteArray))
      }
    }
    return UploadSummary(
      count = files.size,
      totalCount = totalCount,
      totalBytes = totalBytes,
      finishedBytes = finished,
      bytesPerSecond = speed,
      files = files,
    )
  }

  fun pauseAll() {
    call("PauseAllUploadFiles", ByteArray(0))
  }

  fun resumeAll() {
    call("ResumeAllUploadFiles", ByteArray(0))
  }

  fun cloudConfig(cloudName: String, userName: String): CloudConfig {
    val raw = call("GetCloudAPIConfig", fieldString(1, cloudName) + fieldString(2, userName))
    if (raw.isEmpty()) throw IllegalStateException("CD2 未返回云 API 配置")
    val fields = parse(raw)
    fun long(field: Int): Long? = fields.firstOrNull { it.first == field && it.second == 0 }?.third as? Long
    return CloudConfig(
      cloudName = cloudName,
      userName = userName,
      maxUploadThreads = long(11)?.toInt(),
      maxDownloadThreads = long(1)?.toInt(),
    )
  }

  /** 只改 maxUploadThreads，其余字段原样回写（避免碰坏其它配置）。 */
  fun setUploadThreads(cloudName: String, userName: String, threads: Int): CloudConfig {
    val current = call("GetCloudAPIConfig", fieldString(1, cloudName) + fieldString(2, userName))
    if (current.isEmpty()) throw IllegalStateException("CD2 未返回云 API 配置")
    val patched = patchVarintField(current, 11, threads.toLong())
    call("SetCloudAPIConfig", fieldString(1, cloudName) + fieldString(2, userName) + fieldBytes(3, patched))
    return cloudConfig(cloudName, userName)
  }

  // ── gRPC-web 传输 ─────────────────────────────────────
  private fun token(): String {
    val text = java.io.File(tokenFile).readText()
    // api_tokens.json 是 { "<uuid>": {...} }，取第一个 key 作为 token
    return Regex("\"([0-9a-fA-F-]{36})\"").find(text)?.groupValues?.get(1)
      ?: throw IllegalStateException("CD2 token 文件里没有找到 token")
  }

  private fun call(method: String, payload: ByteArray): ByteArray {
    val body = ByteArray(5 + payload.size)
    body[0] = 0
    body[1] = ((payload.size ushr 24) and 0xFF).toByte()
    body[2] = ((payload.size ushr 16) and 0xFF).toByte()
    body[3] = ((payload.size ushr 8) and 0xFF).toByte()
    body[4] = (payload.size and 0xFF).toByte()
    payload.copyInto(body, 5)
    val req =
      HttpRequest
        .newBuilder(URI.create("$baseUrl/clouddrive.CloudDriveFileSrv/$method"))
        .timeout(Duration.ofSeconds(20))
        .header("Content-Type", "application/grpc-web+proto")
        .header("Authorization", "Bearer ${token()}")
        .POST(HttpRequest.BodyPublishers.ofByteArray(body))
        .build()
    val resp = http.send(req, HttpResponse.BodyHandlers.ofByteArray())
    if (resp.statusCode() != 200) throw IllegalStateException("CD2 $method HTTP ${resp.statusCode()}")
    return unframe(resp.body())
  }

  /** 去掉 gRPC-web 帧和 trailer，拼回 protobuf 消息体。 */
  private fun unframe(data: ByteArray): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    var i = 0
    while (i + 5 <= data.size) {
      val flag = data[i].toInt() and 0xFF
      val len = ((data[i + 1].toInt() and 0xFF) shl 24) or
        ((data[i + 2].toInt() and 0xFF) shl 16) or
        ((data[i + 3].toInt() and 0xFF) shl 8) or
        (data[i + 4].toInt() and 0xFF)
      val end = minOf(i + 5 + len, data.size)
      if (flag == 0x80) break
      out.write(data, i + 5, end - (i + 5))
      i = i + 5 + len
    }
    return out.toByteArray()
  }

  // ── protobuf 最小实现 ─────────────────────────────────
  private fun parseUploadFile(buf: ByteArray): UploadFile {
    var key = ""
    var size = 0L
    var transferred = 0L
    var status = ""
    var error: String? = null
    parse(buf).forEach { (f, w, v) ->
      if (w == 2 && v is ByteArray) {
        when (f) {
          1 -> key = v.toString(Charsets.UTF_8)
          5 -> status = v.toString(Charsets.UTF_8)
          6 -> error = v.toString(Charsets.UTF_8)
        }
      } else if (w == 0) {
        when (f) {
          3 -> size = v as Long
          4 -> transferred = v as Long
        }
      }
    }
    return UploadFile(key, size, transferred, status, error)
  }

  private fun parse(buf: ByteArray): List<Triple<Int, Int, Any>> {
    val out = mutableListOf<Triple<Int, Int, Any>>()
    var i = 0
    while (i < buf.size) {
      val key = buf[i].toInt() and 0xFF
      i++
      val field = key ushr 3
      val wire = key and 7
      when (wire) {
        0 -> {
          var shift = 0
          var v = 0L
          while (true) {
            val b = buf[i].toInt() and 0xFF
            i++
            v = v or ((b and 0x7F).toLong() shl shift)
            shift += 7
            if (b and 0x80 == 0) break
          }
          out.add(Triple(field, wire, v))
        }
        2 -> {
          var shift = 0
          var len = 0
          while (true) {
            val b = buf[i].toInt() and 0xFF
            i++
            len = len or ((b and 0x7F) shl shift)
            shift += 7
            if (b and 0x80 == 0) break
          }
          out.add(Triple(field, wire, buf.copyOfRange(i, minOf(i + len, buf.size))))
          i += len
        }
        1 -> {
          out.add(Triple(field, wire, readLongLE(buf, i, 8)))
          i += 8
        }
        5 -> {
          out.add(Triple(field, wire, readLongLE(buf, i, 4)))
          i += 4
        }
        else -> return out
      }
    }
    return out
  }

  private fun readLongLE(buf: ByteArray, offset: Int, len: Int): Long {
    var v = 0L
    for (k in 0 until len) v = v or ((buf[offset + k].toLong() and 0xFF) shl (8 * k))
    return v
  }

  private fun varint(v: Long): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    var x = v
    while (true) {
      val b = (x and 0x7F).toInt()
      x = x ushr 7
      if (x == 0L) {
        out.write(b)
        break
      }
      out.write(b or 0x80)
    }
    return out.toByteArray()
  }

  private fun fieldVarint(field: Int, v: Long): ByteArray = varint((field.toLong() shl 3) or 0) + varint(v)

  private fun fieldString(field: Int, s: String): ByteArray = fieldBytes(field, s.toByteArray(Charsets.UTF_8))

  private fun fieldBytes(field: Int, b: ByteArray): ByteArray = varint((field.toLong() shl 3) or 2) + varint(b.size.toLong()) + b

  /** 原位替换某个 varint 字段的取值，其余字节完全保留（实测最稳）。 */
  private fun patchVarintField(buf: ByteArray, field: Int, value: Long): ByteArray {
    var i = 0
    while (i < buf.size) {
      val key = buf[i].toInt() and 0xFF
      val f = key ushr 3
      val wire = key and 7
      val valueStart: Int
      val valueEnd: Int
      if (wire == 0) {
        valueStart = i + 1
        var j = valueStart
        while (j < buf.size && (buf[j].toInt() and 0x80) != 0) j++
        valueEnd = minOf(j + 1, buf.size)
        if (f == field) {
          return buf.copyOfRange(0, i + 1) + varint(value) + buf.copyOfRange(valueEnd, buf.size)
        }
        i = valueEnd
      } else if (wire == 2) {
        var j = i + 1
        var len = 0
        var shift = 0
        while (j < buf.size) {
          val b = buf[j].toInt() and 0xFF
          len = len or ((b and 0x7F) shl shift)
          shift += 7
          j++
          if (b and 0x80 == 0) break
        }
        i = j + len
      } else if (wire == 1) {
        i += 9
      } else if (wire == 5) {
        i += 5
      } else {
        break
      }
    }
    throw IllegalStateException("CD2 配置里没有字段 $field")
  }

  /** 把消息里某个 varint 字段替换成新值，其余字段按原编码写回。 */
  private fun encodeWithField(buf: ByteArray, field: Int, value: Long): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    parse(buf).forEach { (f, w, v) ->
      if (f == field && w == 0) {
        out.write(fieldVarint(field, value))
      } else {
        when (w) {
          0 -> out.write(fieldVarint(f, v as Long))
          2 -> out.write(fieldBytes(f, v as ByteArray))
          1 -> out.write(varint((f.toLong() shl 3) or 1) + (v as Long).toLittleEndian(8))
          5 -> out.write(varint((f.toLong() shl 3) or 5) + (v as Long).toLittleEndian(4))
        }
      }
    }
    return out.toByteArray()
  }

  private fun Long.toLittleEndian(len: Int): ByteArray {
    val b = ByteArray(len)
    for (k in 0 until len) b[k] = ((this ushr (8 * k)) and 0xFF).toByte()
    return b
  }
}
