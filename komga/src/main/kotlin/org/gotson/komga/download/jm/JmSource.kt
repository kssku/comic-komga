package org.gotson.komga.download.jm

import com.fasterxml.jackson.databind.JsonNode
import org.gotson.komga.download.DownloadChapter
import org.gotson.komga.download.DownloadSource
import org.springframework.stereotype.Component

/**
 * 禁漫（jm）源。
 *
 * 结构（见 jm-api-reverse/docs/API.md）：
 *  - `/album?id=` 的 `series[]` 是**章节列表**（jm 的 series = 单话）
 *  - `/comic_read?id=<章节 id>` 返回该话的完整图片 URL
 *  - 封面：`/media/albums/{aid}.jpg`（图床由服务端下发，这里用搜索/详情的 image）
 */
@Component
class JmSource(
  private val client: JmClient,
) : DownloadSource {
  override val id: String = "jm"
  override val displayName: String = "禁漫（jm）"

  /**
   * 每章（id）从 `/comic_read` 拿到的 scramble_id。
   * 2026-12-15：同源下载支持多任务并发，单个 @Volatile 字段会被别的 jm 任务覆盖
   * → 乱序还原用错 id 出废图；改成按 id 存，各自取自己的。
   */
  private val scrambleIds = java.util.concurrent.ConcurrentHashMap<String, Long>()

  /** 保留给旧调用方（并发场景请用 scrambleIdFor） */
  fun lastScrambleId(): Long = scrambleIds.values.maxOrNull() ?: 0L

  fun scrambleIdFor(id: String): Long = scrambleIds[id] ?: 0L

  override fun search(
    keyword: String,
    page: Int,
  ): Map<String, Any?> {
    val data =
      client.get(
        "/search",
        mapOf(
          "search_query" to keyword,
          "page" to page.coerceAtLeast(1).toString(),
          "main_tag" to "0",
          "o" to "mr",
        ),
      )
    val docs =
      data.path("content").map { n ->
        mapOf(
          "id" to n.path("id").asText(),
          "name" to n.path("name").asText(""),
          "image" to n.path("image").asText(""),
          "category" to n.path("category").path("title").asText(""),
          "isSeries" to false,
          "chinese" to !Regex("生肉|日本語|日文原版").containsMatchIn(n.path("name").asText("")),
        )
      }
    return mapOf(
      "total" to data.path("total").asInt(0),
      "docs" to docs,
    )
  }

  override fun latest(page: Int): List<Map<String, Any?>> {
    val data = client.get("/latest")
    val list = if (data.isArray) data else data.path("list")
    return list.map { n ->
      mapOf(
        "id" to n.path("id").asText(),
        "name" to n.path("name").asText(""),
        "category" to n.path("category").path("title").asText(""),
      )
    }
  }

  override fun detail(comicId: String): Map<String, Any?> {
    val data = client.get("/album", mapOf("id" to comicId))
    return mapOf(
      "id" to data.path("id").asText(comicId),
      "title" to data.path("name").asText(""),
      "name" to data.path("name").asText(""),
      "description" to data.path("description").asText(""),
      "author" to data.path("author").joinToString(", ") { it.asText() },
      "tags" to data.path("tags").map { it.asText() },
      // 分类（同人/單本/短篇/韓漫…），供形式标签回填使用
      "category" to data.path("category").path("title").asText(""),
      "seriesId" to data.path("series_id").asText(""),
      "pages" to data.path("total_photos").asInt(0),
      "adddt" to data.path("adddt").asText(""),
      "addtime" to data.path("addtime").asText(""),
      "total_views" to data.path("total_views").asText(""),
    )
  }

  override fun chapters(seriesId: String): List<DownloadChapter> {
    val data = client.get("/album", mapOf("id" to seriesId))
    // 2026-12-16：ID 序列有空号（下架/删除的作品），/album 返回空数组 []。
    // 这不是下载失败，抛 SkipDownloadException 让队列静默跳过，别再刷「没有图片」Failed。
    if (data.isArray && data.isEmpty()) {
      throw org.gotson.komga.download.SkipDownloadException("作品不存在或已下架：$seriesId")
    }
    // CUSTOM FORK 2026-12-16：补缺扫描会撞上多话本子的章节(photo) ID（如 1497619 → series_id=1225539）：
    // /album 对章节 ID 也会回整本的 series 列表，之前误当成本子 ID → 每个章节任务都重复下 62 话整本！
    // series_id 非 0 且不等于入参 → 这是章节 ID，直接跳过，整本由本子 ID 下载。
    val canonical = data.path("series_id").asText("").trim()
    if (canonical.isNotBlank() && canonical != "0" && canonical != seriesId) {
      throw org.gotson.komga.download.SkipDownloadException("章节 ID（属本子 $canonical），跳过由本子统一下载")
    }
    val list = data.path("series")
    if (list.isEmpty) {
      // 单话专辑：series 为空，自己就是一话
      return listOf(
        DownloadChapter(
          id = seriesId,
          title = data.path("name").asText(""),
          pages = data.path("total_photos").asInt(0).takeIf { it > 0 },
          time = null,
        ),
      )
    }
    return list.map { n ->
      val sort = n.path("sort").asText("1")
      val name = n.path("name").asText("")
      DownloadChapter(
        id = n.path("id").asText(),
        title = name.ifBlank { "第 ${sort} 話" },
        pages = null,
        time = null,
      )
    }
  }

  override fun pages(
    comicId: String,
    chapterId: String?,
  ): List<String> {
    val id = chapterId ?: comicId
    val data = client.get("/comic_read", mapOf("id" to id))
    if (data.isArray && data.isEmpty()) {
      throw org.gotson.komga.download.SkipDownloadException("章节/作品不存在或已下架：$id")
    }
    if (scrambleIds.size > 1000) scrambleIds.clear()
    scrambleIds[id] = data.path("scramble_id").asText("0").toLongOrNull() ?: 0L
    return data.path("images").mapNotNull { it.path("image").asText("").takeIf { u -> u.isNotBlank() } }
  }

  /**
   * 封面候选 URL：jm 的图床域名**每次请求都会轮换**，其中一部分不可达
   * （实测 cdn-msp12.jmdanjonproxy.xyz 000，cdn-msp3.jmdanjonproxy.vip 200），
   * 所以返回一组候选，由调用方逐个尝试。
   */
  fun coverUrls(albumId: String): List<String> {
    val hosts = linkedSetOf<String>()
    runCatching {
      val album = client.get("/album", mapOf("id" to albumId))
      val firstEpisode = album.path("series").firstOrNull()?.path("id")?.asText()?.takeIf { it.isNotBlank() } ?: albumId
      val read = client.get("/comic_read", mapOf("id" to firstEpisode))
      read.path("images").firstOrNull()?.path("image")?.asText("")?.let { img ->
        runCatching { java.net.URI.create(img).host }.getOrNull()?.let { hosts.add(it) }
      }
    }
    hosts.addAll(KNOWN_HOSTS)
    return hosts.map { "https://$it/media/albums/$albumId.jpg" }
  }

  companion object {
    // mangrab 常量里的候选图床（2026-12 实测可用的排在前面）
    private val KNOWN_HOSTS =
      listOf(
        "cdn-msp3.jmdanjonproxy.vip",
        "cdn-msp.jmapiproxy1.cc",
        "cdn-msp2.jmapiproxy1.cc",
        "cdn-msp3.jmapiproxy3.cc",
      )
  }

  @Suppress("unused")
  private fun JsonNode.blank(): Boolean = asText("").isBlank()
}
