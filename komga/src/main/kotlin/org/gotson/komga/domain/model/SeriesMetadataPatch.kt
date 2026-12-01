package org.gotson.komga.domain.model

data class SeriesMetadataPatch(
  val title: String?,
  val titleSort: String?,
  val status: SeriesMetadata.Status?,
  val summary: String?,
  val readingDirection: SeriesMetadata.ReadingDirection?,
  val publisher: String?,
  val ageRating: Int?,
  val language: String?,
  val genres: Set<String>?,
  val totalBookCount: Int?,
  val collections: Set<String>,
  // CUSTOM FORK (2026-11-30)：系列级标签。
  //
  // 原来 patch 根本没有这个字段，于是 PG 的 work_tags 只能落到 BOOK_METADATA.TAG，
  // 系列视图（用户实际浏览的层级）永远看不到标签 —— 335,224 个系列里有 292,739
  // 能匹配到标签，却一个都不显示。尾置默认值，现有构造调用不必改。
  val tags: Set<String>? = null,
)
