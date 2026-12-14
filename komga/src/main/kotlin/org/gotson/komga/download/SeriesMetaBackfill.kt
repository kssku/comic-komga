package org.gotson.komga.download

import org.gotson.komga.domain.model.Author
import org.gotson.komga.domain.model.SeriesMetadata.Status
import org.gotson.komga.domain.persistence.BookMetadataRepository
import org.gotson.komga.domain.persistence.BookRepository
import org.gotson.komga.domain.persistence.SeriesMetadataRepository
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * CUSTOM FORK 2026-12-14：按源站 API 回填系列元数据（不只是标题）。
 *
 * 补登记进来的 10 万本书没有 ComicInfo、`comic_meta` 里也没有记录，系列名是 id。
 * 这里逐条打源站 detail，把能拿到的字段都写进 Komga：标题、简介、作者（写首本书，
 * 供系列聚合）、出版社/汉化组、状态、分类(genres)、标签。
 *
 * 每个源站一个独立后台任务，可同时跑（pica/jm 各自的限速互不影响）。
 * 已回填的用 `title_lock=true` 标记，重启不会重跑。
 */
@Component
class SeriesMetaBackfill(
  private val dsl: DSLContext,
  private val sources: DownloadSources,
  private val seriesMetadataRepository: SeriesMetadataRepository,
  private val bookRepository: BookRepository,
  private val bookMetadataRepository: BookMetadataRepository,
) {
  private val logger = LoggerFactory.getLogger(javaClass)

  private class Job {
    val running = AtomicBoolean(false)
    val processed = AtomicInteger(0)
    val updated = AtomicInteger(0)
    val skipped = AtomicInteger(0)
    @Volatile var current: String? = null
    @Volatile var lastError: String? = null
    @Volatile var delayMs: Long = 400
    @Volatile var workers: Int = 1
    @Volatile var thread: Thread? = null
  }

  private val jobs = ConcurrentHashMap<String, Job>()

  private val libs = mapOf("pica" to "PICA", "jm" to "JM", "wnacg" to "WNACG")

  fun status(): List<Map<String, Any?>> =
    jobs.map { (src, j) ->
      mapOf(
        "sourceId" to src,
        "running" to j.running.get(),
        "processed" to j.processed.get(),
        "updated" to j.updated.get(),
        "skipped" to j.skipped.get(),
        "current" to j.current,
        "lastError" to j.lastError,
      )
    }

  fun stop(sourceId: String? = null) {
    jobs.filterKeys { sourceId == null || it == sourceId }.forEach { (_, j) ->
      j.running.set(false)
      j.thread?.interrupt()
    }
  }

  @Synchronized
  fun start(
    sourceId: String,
    delayMs: Long,
    maxItems: Int,
    workers: Int = 1,
  ): Boolean {
    val j = jobs.computeIfAbsent(sourceId) { Job() }
    if (j.running.get()) return false
    j.processed.set(0)
    j.updated.set(0)
    j.skipped.set(0)
    j.lastError = null
    j.delayMs = delayMs
    j.workers = workers.coerceIn(1, 8)
    j.running.set(true)
    j.thread =
      Thread {
        try {
          loop(sourceId, j, maxItems)
        } catch (e: Exception) {
          j.lastError = "${e.javaClass.simpleName}: ${e.message}"
          logger.warn("backfill {} 异常: {}", sourceId, e.message)
        } finally {
          j.running.set(false)
        }
      }.apply {
        isDaemon = true
        name = "meta-backfill-$sourceId"
        start()
      }
    return true
  }

  private fun loop(
    sourceId: String,
    j: Job,
    maxItems: Int,
  ) {
    val source = sources.byId(sourceId) ?: throw IllegalArgumentException("未知源站：$sourceId")
    val libName = libs[sourceId] ?: throw IllegalArgumentException("不支持：$sourceId")
    var cursor: String? = null
    while (j.running.get() && j.processed.get() < maxItems) {
      val rows = candidates(libName, cursor, 50)
      if (rows.isEmpty()) break
      val pool = java.util.concurrent.Executors.newFixedThreadPool(j.workers)
      try {
        for (batch in rows.chunked(j.workers)) {
          val tasks =
            batch.map { (sid, url) ->
              java.util.concurrent.Callable {
                if (!j.running.get() || j.processed.get() >= maxItems) return@Callable
                j.current = sid
                j.processed.incrementAndGet()
                val comicId = comicIdOf(url, sourceId)
                if (comicId == null) {
                  j.skipped.incrementAndGet()
                  return@Callable
                }
                try {
                  val d = source.detail(comicId)
                  if (apply(sid, d, sourceId)) j.updated.incrementAndGet() else j.skipped.incrementAndGet()
                } catch (e: Exception) {
                  j.skipped.incrementAndGet()
                  j.lastError = "${e.javaClass.simpleName}: ${e.message}"
                  logger.debug("backfill {} 失败: {}", comicId, e.message)
                }
                if (j.delayMs > 0) Thread.sleep(j.delayMs)
              }
            }
          pool.invokeAll(tasks)
          cursor = batch.last().first
        }
      } finally {
        pool.shutdownNow()
      }
    }
    logger.info("backfill {} 结束: processed={} updated={} skipped={}", sourceId, j.processed.get(), j.updated.get(), j.skipped.get())
  }

  private fun candidates(
    libName: String,
    cursor: String?,
    limit: Int,
  ): List<Pair<String, String>> {
    val s = DSL.table("series").`as`("s")
    val m = DSL.table("series_metadata").`as`("m")
    val l = DSL.table("library").`as`("l")
    var cond =
      DSL
        .field("l.name")
        .eq(libName)
        .and(DSL.field("s.deleted_date").isNull)
        // title_lock 当「已回填」标记：源站没简介的条目 summary 仍为空，
        // 只看 summary 会导致每次重启都重跑一遍。
        .and(DSL.field("coalesce(m.title_lock,false)").eq(false))
    if (cursor != null) cond = cond.and(DSL.field("s.id").gt(cursor))
    return dsl
      .select(DSL.field("s.id", String::class.java), DSL.field("s.url", String::class.java))
      .from(s)
      .join(l)
      .on(DSL.field("l.id").eq(DSL.field("s.library_id")))
      .leftJoin(m)
      .on(DSL.field("m.series_id").eq(DSL.field("s.id")))
      .where(cond)
      .orderBy(DSL.field("s.id"))
      .limit(limit)
      .fetch()
      .map { it.value1() to it.value2() }
  }

  private fun comicIdOf(
    url: String,
    sourceId: String,
  ): String? {
    val tail = url.trimEnd('/').substringAfterLast('/')
    val re = if (sourceId == "pica") Regex("([0-9a-f]{24})") else Regex("(\\d+)")
    return re.find(tail)?.groupValues?.get(1)
  }

  private fun apply(
    seriesId: String,
    d: Map<String, Any?>,
    sourceId: String,
  ): Boolean {
    val title = ((d["title"] as? String)?.takeIf { it.isNotBlank() } ?: (d["name"] as? String))?.trim()
    if (title.isNullOrBlank()) return false
    val meta = seriesMetadataRepository.findByIdOrNull(seriesId) ?: return false
    val summary = (d["description"] as? String).orEmpty().trim()
    val tags = (d["tags"] as? List<*>)?.mapNotNull { it as? String }?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
    val genres =
      when (sourceId) {
        "pica" -> (d["categories"] as? List<*>)?.mapNotNull { it as? String }?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
        else -> (d["category"] as? String)?.takeIf { it.isNotBlank() }?.let { setOf(it) } ?: emptySet()
      }
    val publisher = (d["chineseTeam"] as? String).orEmpty().trim()
    val status = if (d["finished"] == true) Status.ENDED else Status.ONGOING
    val authors =
      (d["author"] as? String).orEmpty()
        .split(',', '、', ';', '/')
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()

    seriesMetadataRepository.update(
      meta.copy(
        title = title,
        titleSort = title,
        titleLock = true,
        summary = summary.ifBlank { meta.summary },
        summaryLock = meta.summaryLock || summary.isNotBlank(),
        publisher = publisher.ifBlank { meta.publisher },
        publisherLock = meta.publisherLock || publisher.isNotBlank(),
        status = status,
        statusLock = meta.statusLock || d.containsKey("finished"),
        genres = if (genres.isEmpty()) meta.genres else genres,
        genresLock = meta.genresLock || genres.isNotEmpty(),
        tags = if (tags.isEmpty()) meta.tags else tags,
        tagsLock = meta.tagsLock || tags.isNotEmpty(),
      ),
    )

    // 作者：Komga 的系列作者是从书聚合出来的，写到第一本书上
    if (authors.isNotEmpty()) {
      runCatching {
        val firstBook = bookRepository.findAllBySeriesId(seriesId).minByOrNull { it.name }
        val bm = firstBook?.let { bookMetadataRepository.findByIdOrNull(it.id) }
        if (bm != null && bm.authors.isEmpty()) {
          bookMetadataRepository.update(
            bm.copy(authors = authors.map { Author(it, "Writer") }, authorsLock = true),
          )
        }
      }.onFailure { logger.debug("写作者失败 {}: {}", seriesId, it.message) }
    }
    return true
  }
}
