package org.gotson.komga.download

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.sql.Connection
import java.sql.DriverManager

/**
 * 下载完成后把「身份」写进**统一元数据模型**（comic_meta.work / volume / archive_file）。
 *
 * 键约定（与 docs/metadata-unified-schema.md 一致）：
 *  - 单行本：work_id = volume_id = 漫画 id，seq = 1，layout = oneshots
 *  - 系列本：work_id = 系列 id，volume_id = **章节 id**，seq = 章节序号，layout = series
 *
 * 写入失败只 warn，绝不影响下载结果。
 */
@Service
class ComicMetaWriter(
  @param:Value("\${komga.comic-meta.enabled:false}") private val enabled: Boolean = false,
  @param:Value("\${komga.comic-meta.db-url:}") private val dbUrl: String = "",
  @param:Value("\${komga.comic-meta.db-user:}") private val dbUser: String = "",
  @param:Value("\${komga.comic-meta.db-password:}") private val dbPassword: String = "",
  @param:Value("\${komga.comic-meta.db-schema:comic_meta}") private val dbSchema: String = "comic_meta",
) {
  private val logger = LoggerFactory.getLogger(javaClass)
  private val schema = if (dbSchema.isBlank()) "" else "$dbSchema."

  data class Record(
    val site: String,
    val workId: String,
    // 可空：批量登记路径没有源站章节 id，只写 work + archive_file（volume 主键是 site+volume_id，
    // 不能用卷号冒充，否则不同作品会撞同一个 volume_id）
    val volumeId: String? = null,
    val seq: Int,
    val relPath: String,
    val bytes: Long,
    val layout: String,
    val bucket: String?,
    val workTitle: String? = null,
    val volumeTitle: String? = null,
    val pageCount: Int? = null,
  )

  /** 这本书是否已经下载过（archive_file 有记录）。volumeId 传 null 表示查 work 级。 */
  fun exists(
    site: String,
    workId: String,
    volumeId: String?,
  ): Boolean {
    if (!enabled || dbUrl.isBlank()) return false
    return runCatching {
      connection().use { conn ->
        val sql =
          if (volumeId == null) {
            "SELECT 1 FROM ${schema}archive_file WHERE site=? AND work_id=? AND volume_id IS NULL LIMIT 1"
          } else {
            "SELECT 1 FROM ${schema}archive_file WHERE site=? AND work_id=? AND volume_id=? LIMIT 1"
          }
        conn.prepareStatement(sql).use { st ->
          st.setString(1, site)
          st.setString(2, workId)
          if (volumeId != null) st.setString(3, volumeId)
          st.executeQuery().next()
        }
      }
    }.getOrDefault(false)
  }

  /** 一批 work_id 里哪些已经下载过（用于搜索结果打「已下载」标记）。 */
  fun existingWorkIds(
    site: String,
    ids: Collection<String>,
  ): Set<String> {
    if (!enabled || dbUrl.isBlank() || ids.isEmpty()) return emptySet()
    return runCatching {
      connection().use { conn ->
        val inClause = ids.joinToString(",") { "?" }
        conn.prepareStatement(
          "SELECT DISTINCT work_id FROM ${schema}archive_file WHERE site=? AND work_id IN ($inClause)",
        ).use { st ->
          st.setString(1, site)
          ids.forEachIndexed { i, id -> st.setString(i + 2, id) }
          val rs = st.executeQuery()
          val out = mutableSetOf<String>()
          while (rs.next()) out += rs.getString(1)
          out
        }
      }
    }.getOrDefault(emptySet())
  }

  fun record(r: Record) {
    if (!enabled || dbUrl.isBlank()) return
    runCatching {
      connection().use { conn ->
        upsertWork(conn, r)
        // volume / archive_state 以 volume_id 为键；没有真实章节 id 时跳过，只留 archive_file（volume_id 为空）
        if (r.volumeId != null) upsertVolume(conn, r)
        upsertArchiveFile(conn, r)
        if (r.volumeId != null) upsertArchiveState(conn, r)
      }
    }.onFailure { logger.warn("写元数据失败 {} / {}: {}", r.site, r.volumeId, it.message) }
  }

  /** 该路径是否已经有 archive_file 行（登记路径用它避免覆盖下载器写入的真实 volume_id）。 */
  fun existsPath(
    site: String,
    relPath: String,
  ): Boolean {
    if (!enabled || dbUrl.isBlank()) return false
    return runCatching {
      connection().use { conn ->
        conn.prepareStatement("SELECT 1 FROM ${schema}archive_file WHERE site=? AND rel_path=? LIMIT 1").use { st ->
          st.setString(1, site)
          st.setString(2, relPath)
          st.executeQuery().next()
        }
      }
    }.getOrDefault(false)
  }

  private fun upsertWork(
    conn: Connection,
    r: Record,
  ) {
    val sql =
      """
      INSERT INTO ${schema}work (site, work_id, title, updated_at)
      VALUES (?, ?, ?, now())
      ON CONFLICT (site, work_id) DO UPDATE SET
        title = COALESCE(NULLIF(EXCLUDED.title, ''), ${schema}work.title),
        updated_at = now()
      """.trimIndent()
    conn.prepareStatement(sql).use { st ->
      st.setString(1, r.site)
      st.setString(2, r.workId)
      st.setString(3, r.workTitle)
      st.executeUpdate()
    }
  }

  private fun upsertVolume(
    conn: Connection,
    r: Record,
  ) {
    val sql =
      """
      INSERT INTO ${schema}volume (site, volume_id, work_id, seq, title, page_count, layout, updated_at)
      VALUES (?, ?, ?, ?, ?, ?, ?, now())
      ON CONFLICT (site, volume_id) DO UPDATE SET
        work_id = EXCLUDED.work_id,
        seq = EXCLUDED.seq,
        title = COALESCE(NULLIF(EXCLUDED.title, ''), ${schema}volume.title),
        page_count = COALESCE(EXCLUDED.page_count, ${schema}volume.page_count),
        updated_at = now()
      """.trimIndent()
    conn.prepareStatement(sql).use { st ->
      st.setString(1, r.site)
      st.setString(2, r.volumeId)
      st.setString(3, r.workId)
      st.setInt(4, r.seq)
      st.setString(5, r.volumeTitle)
      if (r.pageCount != null) st.setInt(6, r.pageCount) else st.setNull(6, java.sql.Types.INTEGER)
      st.setString(7, r.layout)
      st.executeUpdate()
    }
  }

  private fun upsertArchiveFile(
    conn: Connection,
    r: Record,
  ) {
    val sql =
      """
      INSERT INTO ${schema}archive_file (site, work_id, volume_id, seq, layout, bucket, rel_path, bytes, updated_at)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, now())
      ON CONFLICT (site, work_id, seq) DO UPDATE SET
        volume_id = COALESCE(EXCLUDED.volume_id, ${schema}archive_file.volume_id),
        rel_path = EXCLUDED.rel_path,
        bytes = EXCLUDED.bytes,
        layout = EXCLUDED.layout,
        bucket = COALESCE(EXCLUDED.bucket, ${schema}archive_file.bucket),
        updated_at = now()
      """.trimIndent()
    conn.prepareStatement(sql).use { st ->
      st.setString(1, r.site)
      st.setString(2, r.workId)
      st.setString(3, r.volumeId)
      st.setInt(4, r.seq)
      st.setString(5, r.layout)
      st.setString(6, r.bucket)
      st.setString(7, r.relPath)
      st.setLong(8, r.bytes)
      st.executeUpdate()
    }
  }

  private fun upsertArchiveState(
    conn: Connection,
    r: Record,
  ) {
    val sql =
      """
      INSERT INTO ${schema}archive_state (site, volume_id, state, downloaded, retry_count, updated_at)
      VALUES (?, ?, 'done', 1, 0, now())
      ON CONFLICT (site, volume_id) DO UPDATE SET
        state = 'done',
        downloaded = 1,
        updated_at = now()
      """.trimIndent()
    conn.prepareStatement(sql).use { st ->
      st.setString(1, r.site)
      st.setString(2, r.volumeId)
      st.executeUpdate()
    }
  }

  private fun connection(): Connection =
    DriverManager
      .getConnection(dbUrl, dbUser, dbPassword)
      .also { it.autoCommit = true }
}
