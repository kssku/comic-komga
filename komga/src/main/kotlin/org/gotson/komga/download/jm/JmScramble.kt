package org.gotson.komga.download.jm

import org.slf4j.LoggerFactory
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.imageio.ImageIO

/**
 * 禁漫图片乱序还原（不是加密，是确定性分块重排）。
 *
 * 规则（jm-api-reverse/docs/CRYPTO.md §4）：
 *  - `chapter_id < scramble_id` → 0 块
 *  - `chapter_id < 268850` → 10 块
 *  - 否则 x = (chapter_id < 421926 ? 10 : 8)，
 *    `block_num = (ord(md5("{chapter_id}{stem}")[-1]) % x) * 2 + 2`
 *    （取末位字符的 **Unicode 码点**，'a'=97，不是十六进制值）
 *  - gif 恒为 0 块
 *
 * 重排：自下而上切成 bn 条，第 0 条多吃 rem 行，逐条搬到上面。
 */
object JmScramble {
  private val logger = LoggerFactory.getLogger(javaClass)

  fun blockNum(
    chapterId: Long,
    stem: String,
    extension: String,
    scrambleId: Long,
  ): Int {
    if (extension.equals("gif", ignoreCase = true)) return 0
    if (scrambleId <= 0L) return 0
    if (chapterId < scrambleId) return 0
    if (chapterId < 268850L) return 10
    val x = if (chapterId < 421926L) 10 else 8
    val last = md5("$chapterId$stem").last()
    return (last.code % x) * 2 + 2
  }

  /**
   * 输出格式：原格式有编码器就用原格式，没有就退回 PNG（JDK 自带 png 编码器）。
   * 调用方必须按返回值改文件扩展名（webp → png）。
   */
  fun resolveOutputFormat(extension: String): String {
    val fmt = if (extension.equals("png", true)) "png" else extension.lowercase()
    if (ImageIO.getImageWritersByFormatName(fmt).hasNext()) return fmt
    // 2026-12-16：webp 无编码器时退回 JPEG 而不是 PNG——PNG 无损编长条图极慢且体积大几十倍；
    // 漫画页不需要透明通道，JPEG 编码更快、产物小得多（下载/上传都快）。
    return if (ImageIO.getImageWritersByFormatName("jpg").hasNext()) "jpg" else "png"
  }

  /**
   * 还原一张图；解码失败时原样返回（宁可有图，不丢页）。
   * 编码格式可能被回退（webp → png），用 [resolveOutputFormat] 判定。
   */
  fun descramble(
    bytes: ByteArray,
    blockNum: Int,
    extension: String,
  ): ByteArray {
    if (blockNum <= 0) return bytes
    val src =
      runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull() ?: run {
        logger.warn("jm 乱序还原：无法解码图片（{} 字节）", bytes.size)
        return bytes
      }
    val w = src.width
    val h = src.height
    val rem = h % blockNum
    val bh = h / blockNum
    if (w <= 0 || bh <= 0) return bytes

    val format = resolveOutputFormat(extension)
    val dst =
      BufferedImage(
        w,
        h,
        if (format == "jpg" || format == "jpeg") BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_INT_ARGB,
      )
    val g = dst.createGraphics()
    try {
      for (i in 0 until blockNum) {
        val srcY = h - bh * (i + 1) - rem
        val dstY = bh * i + if (i == 0) rem else 0
        val blockH = bh + if (i == 0) rem else 0
        g.drawImage(
          src,
          0, dstY, w, dstY + blockH,
          0, srcY, w, srcY + blockH,
          null,
        )
      }
    } finally {
      g.dispose()
    }

    val out = ByteArrayOutputStream()
    val writer = ImageIO.getImageWritersByFormatName(format).asSequence().firstOrNull()
    if (writer == null) {
      logger.warn("jm 乱序还原：没有 {} 编码器，保持原图", format)
      return bytes
    }
    val ios = ImageIO.createImageOutputStream(out)
    writer.output = ios
    runCatching {
      if (format == "jpg" || format == "jpeg") {
        val param = writer.defaultWriteParam
        if (param.canWriteCompressed()) {
          param.compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT
          param.compressionQuality = 0.9f
        }
        writer.write(null, javax.imageio.IIOImage(dst, null, null), param)
      } else {
        writer.write(dst)
      }
    }.onFailure {
      logger.warn("jm 乱序还原：编码失败 {}", it.message)
      return bytes
    }
    ios.close()
    writer.dispose()
    return out.toByteArray()
  }

  /** 从 URL 取「去扩展名的文件名」，忽略 query/fragment。 */
  fun stemOf(url: String): String {
    val path = url.substringBefore('?').substringBefore('#')
    val file = path.substringAfterLast('/')
    return file.substringBeforeLast('.', file)
  }

  fun extensionOf(url: String): String {
    val path = url.substringBefore('?').substringBefore('#')
    return path.substringAfterLast('/', "").substringAfterLast('.', "").lowercase()
  }

  private fun md5(s: String): String =
    MessageDigest
      .getInstance("MD5")
      .digest(s.toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) }
}
