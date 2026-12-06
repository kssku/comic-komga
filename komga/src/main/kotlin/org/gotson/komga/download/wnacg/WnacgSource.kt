package org.gotson.komga.download.wnacg

import com.fasterxml.jackson.databind.JsonNode
import org.gotson.komga.download.DownloadChapter
import org.gotson.komga.download.DownloadSource

/**
 * wnacg 源（Kotlin 原生实现，M1 阶段）。
 *
 * 已移植：签名握手、detail / chapters / pages 的 JSON 接口。
 * 未移植：搜索（站点是 HTML 页，需要解析）、整本下载与 CBZ 打包（M2）。
 */
class WnacgSource(
  private val client: WnacgClient,
) : DownloadSource {
  override val id: String = "wnacg"
  override val displayName: String = "绅士漫画"

  override fun search(
    keyword: String,
    page: Int,
  ): Map<String, Any?> =
    throw UnsupportedOperationException("wnacg 搜索仍是 HTML 页，M2 再移植；当前请用 mangrab 的搜索接口")

  override fun detail(comicId: String): Map<String, Any?> = WnacgJson.toMap(withCode(client.detail(comicId)))

  override fun chapters(seriesId: String): List<DownloadChapter> {
    val out = mutableListOf<DownloadChapter>()
    var page = 1
    var pages = 1
    while (page <= pages && page <= 30) {
      val data = client.chapters(if (page == 1) seriesId else "$seriesId&page=$page")
      pages = data.path("pages").asInt(1).coerceAtLeast(1)
      data.path("list").forEach { n ->
        val cid = n.path("id").asText()
        if (cid.isNotBlank() && out.none { it.id == cid }) {
          out +=
            DownloadChapter(
              id = cid,
              title = n.path("title").asText(""),
              pages = n.path("pages").asInt(0).takeIf { it > 0 },
              time = n.path("time").asText(null),
            )
        }
      }
      page++
    }
    return out
  }

  override fun pages(
    comicId: String,
    chapterId: String?,
  ): List<String> {
    val data = client.pages(comicId, chapterId)
    // 站点形状：data.pages = [{url: "..."}]（不是字符串数组）
    val pages = data.path("pages")
    if (pages.isArray) {
      return pages
        .mapNotNull { n ->
          if (n.isObject) n.path("url").asText(null) else n.asText(null)
        }
        .filter { it.isNotBlank() && !it.endsWith("shoucang.jpg") }
    }
    throw IllegalStateException("wnacg pages 响应没有 pages 数组：${data.toString().take(200)}")
  }

  private fun withCode(data: JsonNode): JsonNode = data
}
