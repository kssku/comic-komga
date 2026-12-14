package org.gotson.komga.download

/** 源站注册信息（与 mangrab 的 SourceInfo 对齐，供前端选择） */
data class DownloadSourceInfo(
  val id: String,
  val displayName: String,
  val isCurrent: Boolean,
  val hasPublishPage: Boolean,
)

/** 章节（单行本时只有一个） */
data class DownloadChapter(
  val id: String,
  val title: String,
  val pages: Int?,
  val time: String?,
)

/** 源站抽象：每个站点实现自己的搜索/详情/章节/图片列表 */
interface DownloadSource {
  val id: String
  val displayName: String

  /** 搜索：返回 JSON 友好的 Map（先不做强类型，避免与前端反复对齐） */
  fun search(
    keyword: String,
    page: Int,
  ): Map<String, Any?>

  fun detail(comicId: String): Map<String, Any?>

  fun chapters(seriesId: String): List<DownloadChapter>

  /**
   * CUSTOM FORK 2026-12-14：最新作品列表（增量发现用）。
   * 默认返回空，站点支持再覆写；pica 是空关键词 + sort=dd，jm 是 /latest。
   */
  fun latest(page: Int = 1): List<Map<String, Any?>> = emptyList()

  /** 图片地址列表；合集本要带章节 id */
  fun pages(
    comicId: String,
    chapterId: String?,
  ): List<String>
}
