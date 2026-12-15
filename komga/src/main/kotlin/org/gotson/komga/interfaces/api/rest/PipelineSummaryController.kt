package org.gotson.komga.interfaces.api.rest

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.jooq.DSLContext
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 2026-12-15：流水线总览（R3）聚合接口。
 *
 * 把「分析 / 封面任务 / 标签任务 / 归档行数」的当前计数合成一个响应，
 * 供 /pipeline 页与顶栏状态胶囊共用，避免前端为看进度去多次 count。
 * 每项独立 runCatching：缺表（如新建库还没有 cover_tasks）返回 null，不影响整体。
 */
@RestController
@RequestMapping("api/v1/pipeline")
@Tag(name = "Pipeline", description = "流水线总览（只读聚合）")
class PipelineSummaryController(
  private val dsl: DSLContext,
) {
  private val cache = java.util.concurrent.atomic.AtomicReference<Pair<Long, Map<String, Any?>>?>(null)
  private val cacheTtlMs = 15_000L

  @GetMapping("summary")
  @Operation(summary = "Pipeline summary", description = "Aggregated progress counts for media / cover / tag / archive")
  fun summary(): Map<String, Any?> {
    // 2026-12-15：几张大表的 group by 一次约 0.4~0.55s，流水线页 10s 轮询会反复打全库扫描；
    // 加 15s TTL 缓存（单实例，够用），轮询命中缓存时基本零成本。
    val now = System.currentTimeMillis()
    cache.get()?.let { (ts, data) ->
      if (now - ts < cacheTtlMs) return data
    }
    val data =
      mapOf(
        "media" to grouped("select m.status, count(*) from media m join book b on b.id = m.book_id where b.deleted_date is null group by m.status"),
        "coverTasks" to grouped("select state, count(*) from cover_tasks group by state"),
        "tagTasks" to grouped("select state, count(*) from tag_tasks group by state"),
        "coverKeys" to scalar("select count(*) from cover_keys"),
        "archiveFiles" to scalar("select count(*) from comic_meta.archive_file"),
      )
    cache.set(now to data)
    return data
  }

  private fun grouped(sql: String): Map<String, Long>? =
    runCatching {
      dsl.resultQuery(sql).fetch().associate { row ->
        (row.get(0)?.toString() ?: "").lowercase() to ((row.get(1) as? Number)?.toLong() ?: 0L)
      }
    }.getOrNull()

  private fun scalar(sql: String): Long? =
    runCatching { dsl.resultQuery(sql).fetchOne()?.get(0, java.lang.Long::class.java)?.toLong() }.getOrNull()
}
