package org.gotson.komga.download.pica

import org.gotson.komga.download.DownloadChapter
import org.gotson.komga.download.DownloadSource
import org.springframework.stereotype.Component

/**
 * 哔咔（pica）源。
 *
 * 结构：
 *  - 搜索：`POST /comics/advanced-search?page=N`，body `{keyword, sort, categories}`
 *  - 详情：`GET /comics/{id}` → `data.comic`
 *  - 章节：`GET /comics/{id}/eps?page=N` → `data.eps.docs[]`（`_id` / `title` / `order`）
 *  - 图片：`GET /comics/{id}/order/{order}/pages?page=N` → `data.pages.docs[].media`
 *
 * 章节的 `id` 用 **order**（取图端点要的就是 order，原值透传）。
 */
@Component
class PicaSource(
  private val client: PicaClient,
) : DownloadSource {
  override val id: String = "pica"
  override val displayName: String = "哔咔（pica）"

  override fun search(
    keyword: String,
    page: Int,
  ): Map<String, Any?> {
    val data =
      client.post(
        "/comics/advanced-search",
        mapOf("page" to page.coerceAtLeast(1).toString()),
        mapOf("keyword" to keyword, "sort" to "dd", "categories" to emptyList<String>()),
      )
    val comics = data.path("comics")
    val docs =
      comics.path("docs").map { n ->
        mapOf(
          "id" to n.path("_id").asText(),
          "name" to n.path("title").asText(""),
          "image" to (PicaClient.imageUrl(n.path("thumb").path("fileServer").asText(""), n.path("thumb").path("path").asText("")) ?: ""),
          "category" to n.path("categories").joinToString("/") { it.asText() },
          "isSeries" to false,
          // 权威字段：chineseTeam（汉化组）。有值 = 汉化；无值再排除生肉分类。
          "chineseTeam" to n.path("chineseTeam").asText(""),
          "chinese" to (
            n.path("chineseTeam").asText("").isNotBlank() ||
              !n.path("categories").any { it.asText().contains("生肉") }
          ),
        )
      }
    return mapOf(
      "total" to comics.path("total").asInt(0),
      "docs" to docs,
    )
  }

  override fun latest(page: Int): List<Map<String, Any?>> {
    @Suppress("UNCHECKED_CAST")
    val docs = (search("", page)["docs"] as? List<Map<String, Any?>>) ?: emptyList()
    return docs.map { mapOf("id" to it["id"], "name" to it["name"], "category" to it["category"]) }
  }

  override fun detail(comicId: String): Map<String, Any?> {
    val comic = client.get("/comics/$comicId").path("comic")
    return mapOf(
      "id" to comic.path("_id").asText(comicId),
      "title" to comic.path("title").asText(""),
      "name" to comic.path("title").asText(""),
      "description" to comic.path("description").asText(""),
      "author" to comic.path("author").asText(""),
      "tags" to (comic.path("tags").map { it.asText() } + comic.path("categories").map { it.asText() }),
      "categories" to comic.path("categories").map { it.asText() },
      "chineseTeam" to comic.path("chineseTeam").asText(""),
      "finished" to comic.path("finished").asBoolean(false),
      "createdAt" to comic.path("createdAt").asText(""),
      "pubDate" to comic.path("created_at").asText("").take(10),
      "pages" to comic.path("pagesCount").asInt(0),
      // 归档按年份分桶（pica/{oneshots|series}/{year}/…）
      "year" to comic.path("created_at").asText("").take(4).takeIf { it.toIntOrNull() != null },
      "cover" to (PicaClient.imageUrl(comic.path("thumb").path("fileServer").asText(""), comic.path("thumb").path("path").asText("")) ?: ""),
      "chapters" to comic.path("epsCount").asInt(0),
    )
  }

  override fun chapters(seriesId: String): List<DownloadChapter> {
    val out = mutableListOf<DownloadChapter>()
    var page = 1
    while (page <= 50) {
      val eps = client.get("/comics/$seriesId/eps", mapOf("page" to page.toString())).path("eps")
      val docs = eps.path("docs")
      if (docs.isEmpty) break
      docs.forEach { n ->
        val order = n.path("order").asText("")
        out +=
          DownloadChapter(
            id = order.ifBlank { n.path("_id").asText() },
            title = n.path("title").asText("").ifBlank { "第 ${order} 話" },
            pages = null,
            time = n.path("updated_at").asText(null),
          )
      }
      val pages = eps.path("pages").asInt(1)
      if (page >= pages) break
      page++
    }
    return out
  }

  override fun pages(
    comicId: String,
    chapterId: String?,
  ): List<String> {
    val order = chapterId ?: "1"
    val out = mutableListOf<String>()
    var page = 1
    while (page <= 50) {
      val data = client.get("/comics/$comicId/order/$order/pages", mapOf("page" to page.toString()))
      val docs = data.path("pages").path("docs")
      if (docs.isEmpty) break
      docs.forEach { n ->
        val media = n.path("media")
        PicaClient.imageUrl(media.path("fileServer").asText(""), media.path("path").asText(""))?.let { out += it }
      }
      val pages = data.path("pages").path("pages").asInt(1)
      if (page >= pages) break
      page++
    }
    return out
  }
}
