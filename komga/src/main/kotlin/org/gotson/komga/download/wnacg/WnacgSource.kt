package org.gotson.komga.download.wnacg

import com.fasterxml.jackson.databind.JsonNode
import org.gotson.komga.download.DownloadChapter
import org.gotson.komga.download.DownloadSource
import org.springframework.beans.factory.annotation.Value

/**
 * wnacg 源（Kotlin 原生实现，M1 阶段）。
 *
 * 已移植：签名握手、detail / chapters / pages 的 JSON 接口。
 * 未移植：搜索（站点是 HTML 页，需要解析）、整本下载与 CBZ 打包（M2）。
 */
class WnacgSource(
  private val client: WnacgClient,
  // CUSTOM FORK: 图床切 Cloudflare 后，API 给的 wnacg.download 无解析；
  // 改由本机取图服务解析网页版（wncomics.shop）拿 host 绑定签名的有效图链。
  @param:Value("\${komga.download.wnacg.pages-proxy:http://192.168.31.154:8899/wnacg/pages?aid=}")
  private val pagesProxy: String = "",
) : DownloadSource {
  override val id: String = "wnacg"
  override val displayName: String = "绅士漫画"

  override fun search(
    keyword: String,
    page: Int,
  ): Map<String, Any?> {
    val data = client.search(keyword, page)
    val list = data.path("list")
    val docs =
      list.mapNotNull { n ->
        val id = n.path("id").asText()
        if (id.isBlank()) return@mapNotNull null
        mapOf(
          "id" to id,
          "name" to n.path("title").asText(""),
          "image" to ("https:" + n.path("cover").asText("")).replace("https:https:", "https:"),
          "pages" to n.path("pages").asInt(0),
          "category" to n.path("category").asText(""),
          "time" to n.path("time").asText(""),
          // 统一系列模型：搜索结果一律按系列处理
          "isSeries" to true,
          // 汉化判定：分类里的「／漢化」或标题/标签里的汉化字样
          "chinese" to isChinese(n.path("category").asText(""), n.path("title").asText("")),
        )
      }
    return mapOf(
      "searchQuery" to data.path("q").asText(keyword),
      "total" to data.path("count").asLong(0),
      "page" to data.path("page").asInt(page),
      "docs" to docs,
    )
  }

  /**
   * 汉化判定：以 API 的 `category` 为权威（`同人誌／漢化` vs `同人誌／日語`），
   * 标题只在分类缺失时兜底（见 wnacg-api-reverse/docs/API.md §4.3）。
   */
  private fun isChinese(
    category: String,
    title: String,
  ): Boolean {
    if (category.contains("日語") || category.contains("日文")) return false
    if (category.contains("漢化") || category.contains("汉化")) return true
    return Regex("汉化|漢化|中文|中国翻訳|中国翻译|中文翻译").containsMatchIn(title)
  }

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
    // CUSTOM FORK 2026-12-10: API 的图床域名 wnacg.download 无解析，但签名只绑 path、
    // 不绑 host —— 换成同名子域的 qy0.ru 即可用（实测 200）。API 比网页版快且稳。
    val data = client.pages(comicId, chapterId)
    val pages = data.path("pages")
    if (!pages.isArray) throw IllegalStateException("wnacg pages 响应没有 pages 数组：${data.toString().take(200)}")
    val out =
      pages
        .mapNotNull { n -> if (n.isObject) n.path("url").asText(null) else n.asText(null) }
        .filter { it.isNotBlank() && !it.endsWith("shoucang.jpg") }
        .map { u ->
          val full = if (u.startsWith("//")) "https:$u" else u
          full.replace(".wnacg.download", ".qy0.ru")
        }
    if (out.isEmpty()) throw IllegalStateException("作品没有可用图链（可能已删除）")
    return out
  }

  /** 走本机取图服务解析网页版图链（一次请求返回整本图片 URL）。 */
  private fun webPages(comicId: String): List<String> {
    if (pagesProxy.isBlank()) return emptyList()
    val client =
      java.net.http.HttpClient
        .newBuilder()
        .connectTimeout(java.time.Duration.ofSeconds(10))
        .build()
    val req =
      java.net.http.HttpRequest
        .newBuilder(java.net.URI.create(pagesProxy + comicId))
        .timeout(java.time.Duration.ofSeconds(180))
        .GET()
        .build()
    val body = client.send(req, java.net.http.HttpResponse.BodyHandlers.ofString()).body()
    val node = com.fasterxml.jackson.databind.ObjectMapper().readTree(body)
    return node.path("pages").mapNotNull { if (it.isTextual) it.asText() else null }.filter { it.isNotBlank() }
  }

  private fun withCode(data: JsonNode): JsonNode = data
}
