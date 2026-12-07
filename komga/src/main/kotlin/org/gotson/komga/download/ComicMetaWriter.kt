package org.gotson.komga.download

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.sql.Connection
import java.sql.DriverManager

/**
 * 下载完成后把「身份」写进元数据库（comic_meta），与读取端 [ComicMetaRepository] 同源。
 *
 * 为什么必须写：
 *  - `{site}_volumes` 决定标题/标签，没行就只剩数字目录名；
 *  - `archive_file` 是 (site, comic_id, seq) → rel_path 的唯一映射，Komga 的
 *    路径 → comic_id 还原全靠它（见 ComicMetaRepository.comicIdForPath）。
 *
 * 约定（与 mangrab 写入的存量数据保持一致）：
 *  - 单行本：comic_id = 漫画 id，seq = 1，layout = "oneshots"
 *  - 系列本：comic_id = **系列 id**，seq = 章节序号，layout = "series"
 *
 * 写入失败只 warn，绝不影响下载结果。
 */
@Service
class ComicMetaWriter(
  @param:Value("\${komga.comic-meta.enabled:false}") private val enabled: Boolean = false,
  @param:Value("\${komga.comic-meta.db-url:}") private val dbUrl: String = "",
  @param:Value("\${komga.comic-meta.db-user:}") private val dbUser: String = "",
  @param:Value("\${komga.comic-meta.db-password:}") private val dbPassword: String = "",
  @param:Value("\${komga.comic-meta.db-schema:}") private val dbSchema: String = "",
) {
  private val logger = LoggerFactory.getLogger(javaClass)
  private val schema = if (dbSchema.isBlank()) "" else "$dbSchema."

  data class Record(
    val site: String,
    val comicId: String,
    val seq: Int,
    val relPath: String,
    val bytes: Long,
    val layout: String,
    val bucket: String?,
    val bucketYear: Int? = null,
    val title: String? = null,
    val pageCount: Int? = null,
    val sourceUrl: String? = null,
  )

  fun record(r: Record) {
    if (!enabled || dbUrl.isBlank()) return
    runCatching {
      connection().use { conn ->
        if (!r.title.isNullOrBlank()) upsertVolume(conn, r)
        upsertArchiveFile(conn, r)
        upsertArchiveState(conn, r)
      }
    }.onFailure { logger.warn("写元数据失败 {} / {}: {}", r.site, r.comicId, it.message) }
  }

  private fun upsertVolume(
    conn: Connection,
    r: Record,
  ) {
    val sql =
      """
      INSERT INTO ${schema}${r.site}_volumes (comic_id, title, source_url, page_count, updated_at_unix)
      VALUES (?, ?, ?, ?, extract(epoch from now())::bigint)
      ON CONFLICT (comic_id) DO UPDATE SET
        title = COALESCE(NULLIF(EXCLUDED.title, ''), ${schema}${r.site}_volumes.title),
        source_url = COALESCE(EXCLUDED.source_url, ${schema}${r.site}_volumes.source_url),
        page_count = COALESCE(EXCLUDED.page_count, ${schema}${r.site}_volumes.page_count),
        updated_at_unix = EXCLUDED.updated_at_unix
      """.trimIndent()
    conn.prepareStatement(sql).use { st ->
      st.setString(1, r.comicId)
      st.setString(2, r.title)
      st.setString(3, r.sourceUrl)
      if (r.pageCount != null) st.setInt(4, r.pageCount) else st.setNull(4, java.sql.Types.INTEGER)
      st.executeUpdate()
    }
  }

  private fun upsertArchiveFile(
    conn: Connection,
    r: Record,
  ) {
    val sql =
      """
      INSERT INTO ${schema}archive_file (site, comic_id, seq, layout, bucket_year, rel_path, bytes, updated_at, bucket)
      VALUES (?, ?, ?, ?, ?, ?, ?, now(), ?)
      ON CONFLICT (site, comic_id, seq) DO UPDATE SET
        rel_path = EXCLUDED.rel_path,
        bytes = EXCLUDED.bytes,
        layout = EXCLUDED.layout,
        bucket = COALESCE(EXCLUDED.bucket, ${schema}archive_file.bucket),
        updated_at = now()
      """.trimIndent()
    conn.prepareStatement(sql).use { st ->
      st.setString(1, r.site)
      st.setString(2, r.comicId)
      st.setInt(3, r.seq)
      st.setString(4, r.layout)
      if (r.bucketYear != null) st.setInt(5, r.bucketYear) else st.setNull(5, java.sql.Types.INTEGER)
      st.setString(6, r.relPath)
      st.setLong(7, r.bytes)
      st.setString(8, r.bucket)
      st.executeUpdate()
    }
  }

  private fun upsertArchiveState(
    conn: Connection,
    r: Record,
  ) {
    val sql =
      """
      INSERT INTO ${schema}${r.site}_archive (comic_id, state, downloaded, retry_count, updated_at)
      VALUES (?, 'done', 1, 0, extract(epoch from now())::bigint)
      ON CONFLICT (comic_id) DO UPDATE SET
        state = 'done',
        downloaded = 1,
        updated_at = EXCLUDED.updated_at
      """.trimIndent()
    conn.prepareStatement(sql).use { st ->
      st.setString(1, r.comicId)
      st.executeUpdate()
    }
  }

  private fun connection(): Connection =
    DriverManager
      .getConnection(dbUrl, dbUser, dbPassword)
      .also { it.autoCommit = true }
}
