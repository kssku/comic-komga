package org.gotson.komga.download

import org.gotson.komga.domain.model.Book
import org.gotson.komga.domain.persistence.BookRepository
import org.gotson.komga.domain.service.BookLifecycle
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * CUSTOM FORK 2026-12-14：补媒体分析（这是「书能不能读」的前提）。
 *
 * 现状：52 万本书里只有 8 千本 media.status=READY —— 早期从 LRR 迁过来的记录没跑过
 * Komga 的分析，media_page 为空 → 网页阅读器打不开、缩略图也取不到（只有 404）。
 *
 * 这里按媒体状态筛出 UNKNOWN 的书，逐本调 `BookLifecycle.analyzeAndPersist`：
 * 读 zip 中央目录 + 首页尺寸，写入 media / media_page，状态转 READY。
 * 走后台线程，可并发、可停、可续（分析完状态就变了，天然断点）。
 */
@Component
class MediaAnalyzeBackfill(
  private val dsl: DSLContext,
  private val bookRepository: BookRepository,
  private val bookLifecycle: BookLifecycle,
) {
  private val logger = LoggerFactory.getLogger(javaClass)

  private class Job {
    val running = AtomicBoolean(false)
    val processed = AtomicInteger(0)
    val ready = AtomicInteger(0)
    val failed = AtomicInteger(0)
    @Volatile var current: String? = null
    @Volatile var lastError: String? = null
    @Volatile var thread: Thread? = null
    @Volatile var workers: Int = 2
  }

  private val jobs = ConcurrentHashMap<String, Job>()

  fun status(): List<Map<String, Any?>> =
    jobs.map { (k, j) ->
      mapOf(
        "job" to k,
        "running" to j.running.get(),
        "processed" to j.processed.get(),
        "ready" to j.ready.get(),
        "failed" to j.failed.get(),
        "current" to j.current,
        "lastError" to j.lastError,
      )
    }

  fun stop() {
    jobs.values.forEach {
      it.running.set(false)
      it.thread?.interrupt()
    }
  }

  @Synchronized
  fun start(
    libraryName: String?,
    workers: Int,
    maxItems: Int,
  ): Boolean {
    val key = libraryName ?: "ALL"
    val j = jobs.computeIfAbsent(key) { Job() }
    if (j.running.get()) return false
    j.processed.set(0)
    j.ready.set(0)
    j.failed.set(0)
    j.lastError = null
    j.workers = workers.coerceIn(1, 8)
    j.running.set(true)
    j.thread =
      Thread {
        try {
          loop(libraryName, j, maxItems)
        } catch (e: Exception) {
          j.lastError = "${e.javaClass.simpleName}: ${e.message}"
          logger.warn("analyze backfill 异常: {}", e.message)
        } finally {
          j.running.set(false)
        }
      }.apply {
        isDaemon = true
        name = "analyze-backfill-$key"
        start()
      }
    return true
  }

  private fun loop(
    libraryName: String?,
    j: Job,
    maxItems: Int,
  ) {
    val pool = Executors.newFixedThreadPool(j.workers)
    try {
      var cursor: String? = null
      while (j.running.get() && j.processed.get() < maxItems) {
        val rows = candidates(libraryName, cursor, 100)
        if (rows.isEmpty()) break
        for (batch in rows.chunked(j.workers)) {
          val tasks =
            batch.map { bookId ->
              java.util.concurrent.Callable {
                if (!j.running.get() || j.processed.get() >= maxItems) return@Callable
                j.current = bookId
                j.processed.incrementAndGet()
                try {
                  val book = bookRepository.findByIdOrNull(bookId)
                  if (book == null) {
                    j.failed.incrementAndGet()
                  } else {
                    bookLifecycle.analyzeAndPersist(book)
                    j.ready.incrementAndGet()
                  }
                } catch (e: Exception) {
                  j.failed.incrementAndGet()
                  j.lastError = "${e.javaClass.simpleName}: ${e.message}"
                }
              }
            }
          pool.invokeAll(tasks)
          cursor = batch.last()
        }
      }
    } finally {
      pool.shutdownNow()
    }
    logger.info("analyze backfill 结束: processed={} ready={} failed={}", j.processed.get(), j.ready.get(), j.failed.get())
  }

  private fun candidates(
    libraryName: String?,
    cursor: String?,
    limit: Int,
  ): List<String> {
    val b = DSL.table("book").`as`("b")
    val md = DSL.table("media").`as`("md")
    val l = DSL.table("library").`as`("l")
    var cond =
      DSL
        .field("b.deleted_date")
        .isNull
        .and(DSL.field("md.status").eq("UNKNOWN"))
    if (libraryName != null) cond = cond.and(DSL.field("l.name").eq(libraryName))
    if (cursor != null) cond = cond.and(DSL.field("b.id").gt(cursor))
    return dsl
      .select(DSL.field("b.id", String::class.java))
      .from(b)
      .join(md)
      .on(DSL.field("md.book_id").eq(DSL.field("b.id")))
      .join(l)
      .on(DSL.field("l.id").eq(DSL.field("b.library_id")))
      .where(cond)
      .orderBy(DSL.field("b.id"))
      .limit(limit)
      .fetch()
      .map { it.value1() }
  }
}
