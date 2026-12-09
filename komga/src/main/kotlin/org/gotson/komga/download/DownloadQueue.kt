package org.gotson.komga.download

import jakarta.annotation.PostConstruct
import jakarta.annotation.PreDestroy
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 下载队列（M2）：任务落 PG（DOWNLOAD_JOB 表），单线程顺序执行。
 *
 * - 提交即入库（Queued），进程重启后把未完成的重新入队；
 * - 执行中更新 Running / 结束更新 Done/Failed 与体积、路径、错误；
 * - 接口形状按前端需要设计，前端只认这些字段。
 */
@Service
class DownloadQueue(
  private val executor: DownloadExecutor,
  private val dsl: DSLContext,
  // CUSTOM FORK: 同时跑几个下载任务（每个任务内部还有 4 路页面并发）
  @param:Value("\${komga.download.queue-workers:2}") private val queueWorkers: Int = 2,
) {
  private val logger = LoggerFactory.getLogger(javaClass)

  enum class State { Queued, Running, Done, Failed, Cancelled }

  data class Job(
    val id: String,
    val kind: String,
    val sourceId: String,
    val targetId: String,
    val chapterId: String? = null,
    val state: State = State.Queued,
    val message: String? = null,
    val pages: Int = 0,
    val bytes: Long = 0,
    val path: String? = null,
    val title: String? = null,
    val createdAt: Instant? = null,
    val startedAt: Instant? = null,
    val finishedAt: Instant? = null,
  )

  private val pending = LinkedBlockingQueue<String>()
  private val running = AtomicBoolean(true)
  private val workers = mutableListOf<Thread>()
  // 同一源站同时最多几个任务：pica 有 ~1 req/s 的 IP 限速，串行；其它 2 个
  private val sourceSlots = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.Semaphore>()

  private val t = DSL.table(DSL.name("download_job"))

  @PostConstruct
  fun start() {
    // 重启恢复：Running 视为未完成，一并重新排队
    runCatching {
      dsl.update(t).set(DSL.field("state", String::class.java), "Queued").where(DSL.field("state").eq("Running")).execute()
      dsl
        .select(DSL.field("id", String::class.java))
        .from(t)
        .where(DSL.field("state").eq("Queued"))
        .orderBy(DSL.field("created_at"))
        .fetch()
        .forEach { pending.put(it.value1()) }
    }.onFailure { logger.warn("下载队列恢复失败: {}", it.message) }

    repeat(queueWorkers.coerceAtLeast(1)) { i ->
      val th =
        Thread({
          while (running.get()) {
            val id = runCatching { pending.take() }.getOrNull() ?: continue
            runJob(id)
          }
        }, "komga-download-queue-$i").apply {
          isDaemon = true
          start()
        }
      workers += th
    }
  }

  private fun slotFor(sourceId: String) =
    sourceSlots.computeIfAbsent(sourceId) {
      java.util.concurrent.Semaphore(if (it == "pica") 1 else 2)
    }

  @PreDestroy
  fun stop() {
    running.set(false)
    workers.forEach { it.interrupt() }
  }

  fun submit(
    kind: String,
    sourceId: String,
    targetId: String,
    chapterId: String? = null,
  ): Job {
    // CUSTOM FORK: 同一本书已有排队/执行中的任务时直接返回旧任务，避免重复下载。
    runCatching {
      val existing =
        dsl
          .select(DSL.field("id", String::class.java))
          .from(t)
          .where(
            DSL.field("kind").eq(kind)
              .and(DSL.field("source_id").eq(sourceId))
              .and(DSL.field("target_id").eq(targetId))
              .and(
                if (chapterId == null) DSL.field("chapter_id").isNull
                else DSL.field("chapter_id").eq(chapterId),
              )
              .and(DSL.field("state").`in`(State.Queued.name, State.Running.name)),
          ).limit(1)
          .fetchOne()
      if (existing != null) return load(existing.value1())!!
    }
    val id = UUID.randomUUID().toString().replace("-", "").substring(0, 12)
    dsl
      .insertInto(t)
      .set(DSL.field("id", String::class.java), id)
      .set(DSL.field("kind", String::class.java), kind)
      .set(DSL.field("source_id", String::class.java), sourceId)
      .set(DSL.field("target_id", String::class.java), targetId)
      .set(DSL.field("chapter_id", String::class.java), chapterId)
      .set(DSL.field("state", String::class.java), State.Queued.name)
      .execute()
    pending.put(id)
    return load(id)!!
  }

  fun list(limit: Int = 50): List<Job> {
    val jobs =
      dsl
        .select()
        .from(t)
        .orderBy(DSL.field("created_at").desc())
        .limit(limit)
        .fetch()
        .map { it.toJob() }
    if (jobs.isEmpty()) return jobs
    // CUSTOM FORK: 队列里显示书名，按 (site, work_id) 从统一元数据批量取
    val titles = runCatching { titlesFor(jobs) }.getOrDefault(emptyMap())
    return jobs.map { it.copy(title = titles["${it.sourceId}\u0000${it.targetId}"]) }
  }

  private fun titlesFor(jobs: List<Job>): Map<String, String?> {
    val work = DSL.table(DSL.name("comic_meta", "work"))
    val out = mutableMapOf<String, String?>()
    jobs.groupBy { it.sourceId }.forEach { (site, list) ->
      val ids = list.map { it.targetId }.distinct()
      dsl
        .select(DSL.field("work_id"), DSL.field("title"))
        .from(work)
        .where(DSL.field("site").eq(site).and(DSL.field("work_id").`in`(ids)))
        .fetch()
        .forEach { r ->
          out["$site\u0000${r.get(DSL.field("work_id"), String::class.java)}"] =
            r.get(DSL.field("title"), String::class.java)
        }
    }
    return out
  }

  fun cancel(id: String): Boolean =
    dsl
      .update(t)
      .set(DSL.field("state", String::class.java), State.Cancelled.name)
      .set(DSL.field("finished_at", LocalDateTime::class.java), LocalDateTime.now())
      .where(DSL.field("id").eq(id).and(DSL.field("state").eq(State.Queued.name)))
      .execute() > 0

  /** 清掉指定状态的已完成任务，返回删除条数。 */
  fun cleanup(states: List<String>): Int =
    dsl
      .deleteFrom(t)
      .where(DSL.field("state").`in`(states))
      .execute()

  /** 把失败的任务重新放回队列。 */
  fun retry(id: String): Boolean {
    val ok =
      dsl
        .update(t)
        .set(DSL.field("state", String::class.java), State.Queued.name)
        .set(DSL.field("message", String::class.java), null as String?)
        .set(DSL.field("started_at", LocalDateTime::class.java), null as LocalDateTime?)
        .set(DSL.field("finished_at", LocalDateTime::class.java), null as LocalDateTime?)
        .where(DSL.field("id").eq(id).and(DSL.field("state").eq(State.Failed.name)))
        .execute() > 0
    if (ok) pending.put(id)
    return ok
  }

  private fun load(id: String): Job? =
    dsl.select().from(t).where(DSL.field("id").eq(id)).fetchOne()?.toJob()

  private fun runJob(id: String) {
    val job = load(id) ?: return
    if (job.state != State.Queued) return
    val slot = slotFor(job.sourceId)
    slot.acquire()
    try {
      // 拿到槽位后再确认一次，避免同一任务被两个 worker 抢到
      val fresh = load(id) ?: return
      if (fresh.state != State.Queued) return
      update(id, State.Running, startedAt = LocalDateTime.now())
      try {
      if (job.kind == "series") {
        val result = executor.fetchSeries(job.sourceId, job.targetId)
        update(
          id,
          if (result.failures.isEmpty()) State.Done else State.Failed,
          message = result.failures.joinToString("; ").takeIf { it.isNotBlank() },
          pages = result.chapters,
          bytes = result.bytes,
          path = result.paths.firstOrNull(),
          finishedAt = LocalDateTime.now(),
        )
      } else {
        val result = executor.fetch(job.sourceId, job.targetId, job.chapterId)
        update(
          id,
          State.Done,
          message = result.registered,
          pages = result.pages,
          bytes = result.bytes,
          path = result.path,
          finishedAt = LocalDateTime.now(),
        )
      }
      } catch (e: Exception) {
        logger.warn("下载任务失败 {}: {}", id, e.message)
        update(id, State.Failed, message = e.message, finishedAt = LocalDateTime.now())
      }
    } finally {
      slot.release()
    }
  }

  private fun update(
    id: String,
    state: State,
    message: String? = null,
    pages: Int? = null,
    bytes: Long? = null,
    path: String? = null,
    startedAt: LocalDateTime? = null,
    finishedAt: LocalDateTime? = null,
  ) {
    var q = dsl.update(t).set(DSL.field("state", String::class.java), state.name)
    message?.let { q = q.set(DSL.field("message", String::class.java), it) }
    pages?.let { q = q.set(DSL.field("pages", Int::class.java), it) }
    bytes?.let { q = q.set(DSL.field("bytes", Long::class.java), it) }
    path?.let { q = q.set(DSL.field("path", String::class.java), it) }
    startedAt?.let { q = q.set(DSL.field("started_at", LocalDateTime::class.java), it) }
    finishedAt?.let { q = q.set(DSL.field("finished_at", LocalDateTime::class.java), it) }
    q.where(DSL.field("id").eq(id)).execute()
  }

  private fun org.jooq.Record.toJob(): Job {
    fun s(name: String) = get(DSL.field(name), String::class.java)
    fun ldt(name: String) = get(DSL.field(name), LocalDateTime::class.java)?.toInstant(ZoneOffset.UTC)
    return Job(
      id = s("id") ?: "",
      kind = s("kind") ?: "oneshot",
      sourceId = s("source_id") ?: "",
      targetId = s("target_id") ?: "",
      chapterId = s("chapter_id"),
      state = runCatching { State.valueOf(s("state") ?: "Queued") }.getOrDefault(State.Queued),
      message = s("message"),
      pages = get(DSL.field("pages"), Int::class.java) ?: 0,
      bytes = get(DSL.field("bytes"), Long::class.java) ?: 0,
      path = s("path"),
      createdAt = ldt("created_at"),
      startedAt = ldt("started_at"),
      finishedAt = ldt("finished_at"),
    )
  }
}
