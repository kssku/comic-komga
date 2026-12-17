package org.gotson.komga.interfaces.api.rest

import com.fasterxml.jackson.databind.ObjectMapper
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.gotson.komga.application.tasks.TasksRepository
import org.gotson.komga.download.DownloadQueue
import org.jooq.DSLContext
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.nio.file.Files
import java.nio.file.Path

/**
 * 2026-12-15：流水线总览聚合接口。
 * 2026-12-17：升级为统一流水线状态源——把下载队列、内部任务队列、上传状态、
 * 抽查完整性、全量巡检、迁移进度全部并入同一响应，前端顶栏胶囊与 /pipeline 共用。
 * 每项独立 runCatching：缺表/缺文件返回 null，不影响整体。
 */
@RestController
@RequestMapping("api/v1/pipeline")
@Tag(name = "Pipeline", description = "流水线总览（统一状态聚合）")
class PipelineSummaryController(
  private val dsl: DSLContext,
  private val queue: DownloadQueue,
  private val tasksRepository: TasksRepository,
  private val objectMapper: ObjectMapper,
  @param:Value("\${komga.download.upload-status-file:/data/downloads/upload_status.json}")
  private val uploadStatusFile: String,
  @param:Value("\${komga.download.integrity-status-file:/data/downloads/integrity_status.json}")
  private val integrityStatusFile: String,
  @param:Value("\${komga.download.integrity-patrol-file:/data/downloads/integrity_patrol.json}")
  private val integrityPatrolFile: String,
) {
  private val cache = java.util.concurrent.atomic.AtomicReference<Pair<Long, Map<String, Any?>>?>(null)
  private val cacheTtlMs = 10_000L

  @GetMapping("summary")
  @Operation(summary = "Pipeline summary", description = "Aggregated status for download / upload / tasks / media / cover / tag / integrity / migration")
  fun summary(): Map<String, Any?> {
    val now = System.currentTimeMillis()
    cache.get()?.let { (ts, data) ->
      if (now - ts < cacheTtlMs) return data
    }
    val data =
      mapOf(
        "generatedAt" to now,
        "media" to grouped("select m.status, count(*) from media m join book b on b.id = m.book_id where b.deleted_date is null group by m.status"),
        "coverTasks" to grouped("select state, count(*) from cover_tasks group by state"),
        "tagTasks" to grouped("select state, count(*) from tag_tasks group by state"),
        "coverKeys" to scalar("select count(*) from cover_keys"),
        "archiveFiles" to scalar("select count(*) from comic_meta.archive_file"),
        "queue" to runCatching { queue.stats() }.getOrNull(),
        "tasks" to runCatching { tasksRepository.countBySimpleType() }.getOrNull(),
        "upload" to readJsonFile(uploadStatusFile),
        "integrity" to readJsonFile(integrityStatusFile),
        "integrityPatrol" to readJsonFile(integrityPatrolFile),
        "migration" to migrationCounts(),
        "recentJobs" to recentJobs(),
      )
    cache.set(now to data)
    return data
  }

  @PostMapping("cover/retry-failed")
  @PreAuthorize("hasRole('ADMIN')")
  fun retryFailedCovers(): Map<String, Any?> = retryFailed("cover_tasks")

  @PostMapping("tag/retry-failed")
  @PreAuthorize("hasRole('ADMIN')")
  fun retryFailedTags(): Map<String, Any?> = retryFailed("tag_tasks")

  private fun retryFailed(table: String): Map<String, Any?> {
    val n =
      runCatching { dsl.execute("update $table set state='new', err=null where state='failed'") }
        .getOrElse { throw ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, it.message) }
    cache.set(null)
    return mapOf("requeued" to n)
  }

  private fun readJsonFile(path: String): Any? {
    val p = Path.of(path)
    if (!Files.isRegularFile(p)) return null
    return runCatching {
      @Suppress("UNCHECKED_CAST")
      val raw = objectMapper.readValue(p.toFile(), Map::class.java) as MutableMap<String, Any?>
      val pending = raw["pending"]
      if (pending is List<*>) {
        raw["pendingCount"] = pending.size
        if (pending.size > 20) raw["pending"] = pending.take(20)
      }
      raw
    }.getOrNull()
  }

  private fun recentJobs(): List<Map<String, Any?>>? =
    runCatching {
      dsl
        .resultQuery(
          "select id, source_id, target_id, coalesce(title,''), state, pages, done_pages, failed_pages, " +
            "coalesce(error_kind,''), coalesce(left(message,160),''), to_char(created_at,'MM-DD HH24:MI') " +
            "from download_job order by created_at desc limit 12",
        ).fetch()
        .map { row ->
          mapOf(
            "id" to row.get(0)?.toString(),
            "source" to row.get(1)?.toString(),
            "targetId" to row.get(2)?.toString(),
            "title" to row.get(3)?.toString(),
            "state" to row.get(4)?.toString(),
            "pages" to ((row.get(5) as? Number)?.toInt() ?: 0),
            "donePages" to ((row.get(6) as? Number)?.toInt() ?: 0),
            "failedPages" to ((row.get(7) as? Number)?.toInt() ?: 0),
            "errorKind" to row.get(8)?.toString(),
            "message" to row.get(9)?.toString(),
            "createdAt" to row.get(10)?.toString(),
          )
        }
    }.getOrNull()

  private fun migrationCounts(): Map<String, Long>? =
    runCatching {
      dsl
        .resultQuery(
          "select l.name, count(*) from series s join library l on l.id = s.library_id " +
            "where s.deleted_date is null and s.url like '%/oneshots/%' group by l.name",
        ).fetch()
        .associate { row ->
          (row.get(0)?.toString() ?: "") to ((row.get(1) as? Number)?.toLong() ?: 0L)
        }
    }.getOrNull()

  private fun grouped(sql: String): Map<String, Long>? =
    runCatching {
      dsl.resultQuery(sql).fetch().associate { row ->
        (row.get(0)?.toString() ?: "").lowercase() to ((row.get(1) as? Number)?.toLong() ?: 0L)
      }
    }.getOrNull()

  private fun scalar(sql: String): Long? =
    runCatching { dsl.resultQuery(sql).fetchOne()?.get(0, java.lang.Long::class.java)?.toLong() }.getOrNull()
}
