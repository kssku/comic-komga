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
  // CUSTOM FORK: 同时跑几个下载任务（每个任务内部还有 N 路页面并发）
  // 2026-12-11: 改成运行时可变，线程先按上限建好，靠 DownloadTuning.workers 门控
  private val tuning: DownloadTuning,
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
    val donePages: Int = 0,
    val failedPages: Int = 0,
    val errorKind: String? = null,
    // 仅详情接口返回；列表里为 null，避免每行都带一长串状态
    val pageStates: String? = null,
    val bytes: Long = 0,
    val path: String? = null,
    val title: String? = null,
    val createdAt: Instant? = null,
    val startedAt: Instant? = null,
    val finishedAt: Instant? = null,
  )

  private val pending = LinkedBlockingQueue<String>()
  // CUSTOM FORK 2026-12-13：全局暂停（跑完手上的任务就停，队列里的不动）
  private val paused = AtomicBoolean(false)
  // 运行中任务的取消请求（协作式：进度回调里检查）
  private val cancelRequested = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
  private val running = AtomicBoolean(true)
  private val workers = mutableListOf<Thread>()
  // 同一源站同时最多几个任务：pica 有 ~1 req/s 的 IP 限速，串行；其它 2 个
  private val sourceSlots = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.Semaphore>()

  private val t = DSL.table(DSL.name("download_job"))

  @PostConstruct
  fun start() {
    // 重启恢复：Running 视为未完成，一并重新排队
    runCatching {
      // 重启恢复：Running 视为未完成重新排队，同时清掉上一轮的页级进度（否则队列会显示假进度）
      dsl
        .update(t)
        .set(DSL.field("state", String::class.java), "Queued")
        .set(DSL.field("done_pages", Int::class.java), 0)
        .set(DSL.field("failed_pages", Int::class.java), 0)
        .set(DSL.field("page_states", String::class.java), null as String?)
        .set(DSL.field("started_at", LocalDateTime::class.java), null as LocalDateTime?)
        .where(DSL.field("state").eq("Running"))
        .execute()
      dsl
        .select(DSL.field("id", String::class.java))
        .from(t)
        .where(DSL.field("state").eq("Queued"))
        .orderBy(DSL.field("created_at"))
        .fetch()
        .forEach { pending.put(it.value1()) }
      // CUSTOM FORK 2026-12-13：老版本失败行没有 message/error_kind，归成 legacy，
      // 否则统计里会有一批「无分类」的失败，看起来像统计漏算。
      runCatching {
        dsl
          .update(t)
          .set(DSL.field("error_kind", String::class.java), "legacy")
          // 老行还留着上一轮的页级计数，重置掉，免得列表里出现「8/40 失败」的假进度
          .set(DSL.field("done_pages", Int::class.java), 0)
          .set(DSL.field("failed_pages", Int::class.java), 0)
          .set(DSL.field("page_states", String::class.java), null as String?)
          .where(
            DSL.field("state").eq("Failed")
              .and(DSL.field("message").isNull.or(DSL.field("message").eq(""))),
          ).execute()
      }
    }.onFailure { logger.warn("下载队列恢复失败: {}", it.message) }

    repeat(tuning.maxWorkers) { i ->
      val th =
        Thread({
          while (running.get()) {
            // 超出当前允许的工作线程数就空转等待，支持热扩容/缩容
            if (i >= tuning.workers.get() || paused.get()) {
              runCatching { Thread.sleep(300) }
              continue
            }
            val id = runCatching { pending.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull() ?: continue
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
      // CUSTOM FORK 2026-12-14：pica 的 1 req/s 是**每 IP**，实测每本只花 3~4 次 API 调用
      // （16 页的书 6 秒跑完 ≈ 0.6 req/s），单槽跑不满限速。
      // 放到 2 路并发 ≈ 1.2 req/s 上限，仍在礼貌范围内；再高就要上多出口了。
      java.util.concurrent.Semaphore(if (it == "pica") tuning.picaWorkers else tuning.maxWorkers)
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
    // CUSTOM FORK 2026-12-13：入队时就把书名记下来，队列不必等下载完成才有标题
    title: String? = null,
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
    // 2026-12-16：并发提交撞唯一索引时：先找活跃任务返回；若冲突方瞬间已结束（Failed/Done）查不到活跃，
    // 就重试插入（最多 3 次），避免 500
    var attempt = 0
    while (true) {
      try {
        dsl
          .insertInto(t)
          .set(DSL.field("id", String::class.java), id)
          .set(DSL.field("kind", String::class.java), kind)
          .set(DSL.field("source_id", String::class.java), sourceId)
          .set(DSL.field("target_id", String::class.java), targetId)
          .set(DSL.field("chapter_id", String::class.java), chapterId)
          .set(DSL.field("state", String::class.java), State.Queued.name)
          .set(DSL.field("title", String::class.java), title?.take(500))
          .execute()
        break
      } catch (e: org.jooq.exception.DataAccessException) {
        val existingId =
          runCatching {
            dsl
              .select(DSL.field("id", String::class.java))
              .from(t)
              .where(
                DSL.field("kind").eq(kind)
                  .and(DSL.field("source_id").eq(sourceId))
                  .and(DSL.field("target_id").eq(targetId))
                  .and(if (chapterId == null) DSL.field("chapter_id").isNull else DSL.field("chapter_id").eq(chapterId))
                  .and(DSL.field("state").`in`(State.Queued.name, State.Running.name)),
              ).orderBy(DSL.field("created_at")).limit(1)
              .fetchOne()
              ?.value1()
          }.getOrNull()
        if (existingId != null) return load(existingId)!!
        attempt++
        if (attempt >= 3) throw e
      }
    }
    pending.put(id)
    return load(id)!!
  }

  /**
   * CUSTOM FORK 2026-12-13：搜索结果里哪些书已经在队列里（Queued/Running）。
   * 前端据此把按钮置灰，避免刷新后“已入队”标记丢失又重复点。
   */
  fun pendingTargets(sourceId: String, ids: List<String>): Set<String> {
    if (ids.isEmpty()) return emptySet()
    return runCatching {
      dsl
        .select(DSL.field("target_id", String::class.java))
        .from(t)
        .where(
          DSL.field("source_id").eq(sourceId)
            .and(DSL.field("target_id").`in`(ids))
            .and(DSL.field("state").`in`(State.Queued.name, State.Running.name)),
        )
        .fetch()
        .map { it.value1() }
        .toSet()
    }.getOrDefault(emptySet())
  }

  /** 暂停/恢复队列：已在跑的任务会跑完，Queued 的留在库里等恢复。 */
  fun setPaused(value: Boolean): Boolean {
    paused.set(value)
    return paused.get()
  }

  fun isPaused(): Boolean = paused.get()

  fun list(limit: Int = 100): List<Job> {
    // CUSTOM FORK 2026-12-13：运行中的任务优先排在最前，避免被大量排队任务挤出首页
    val runningFirst = DSL.case_().`when`(DSL.field("state").eq("Running"), 0).otherwise(1)
    val jobs =
      dsl
        .select()
        .from(t)
        .orderBy(runningFirst.asc(), DSL.field("created_at").desc())
        .limit(limit)
        .fetch()
        .map { it.toJob() }
    if (jobs.isEmpty()) return jobs
    // CUSTOM FORK: 队列里显示书名，按 (site, work_id) 从统一元数据批量取
    val titles = runCatching { titlesFor(jobs) }.getOrDefault(emptyMap())
    return jobs.map {
      val meta = titles["${it.sourceId}\u0000${it.targetId}"]
      it.copy(title = it.title ?: meta, pageStates = null)
    }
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

  /**
   * 取消任务：Queued 直接改状态；Running 置协作式取消标记，
   * 由页级进度回调抛出 CancellationException 让任务提前收尾（大书不必等到最后）。
   */
  fun cancel(id: String): Boolean {
    val queued =
      dsl
        .update(t)
        .set(DSL.field("state", String::class.java), State.Cancelled.name)
        .set(DSL.field("finished_at", LocalDateTime::class.java), LocalDateTime.now(java.time.ZoneOffset.UTC))
        .where(DSL.field("id").eq(id).and(DSL.field("state").eq(State.Queued.name)))
        .execute() > 0
    if (queued) return true
    val running = load(id)?.state == State.Running
    if (running) cancelRequested.add(id)
    return running
  }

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
        .set(DSL.field("done_pages", Int::class.java), 0)
        .set(DSL.field("failed_pages", Int::class.java), 0)
        .set(DSL.field("page_states", String::class.java), null as String?)
        .set(DSL.field("error_kind", String::class.java), null as String?)
        .where(DSL.field("id").eq(id).and(DSL.field("state").eq(State.Failed.name)))
        .execute() > 0
    if (ok) pending.put(id)
    return ok
  }

  fun detail(id: String): Job? = load(id)

  /** 页级进度回写（执行器已按 1s 节流，这里直接写） */
  private fun throttledProgress(id: String): (Int, Int, Int, String, Long) -> Unit {
    var lastEmit = 0L
    return { d, f, total, st, bytes ->
      if (id in cancelRequested) throw java.util.concurrent.CancellationException("已取消")
      val now = System.currentTimeMillis()
      if (now - lastEmit >= 400 || (total > 0 && d + f >= total)) {
        lastEmit = now
        progressUpdate(id, d, f, total, st, bytes)
      }
    }
  }

  /** 只写实时 bytes（系列任务用，不碰 done_pages/pages/page_states）。 */
  private fun byteUpdate(id: String, bytes: Long) {
    if (bytes <= 0) return
    runCatching {
      dsl
        .update(t)
        .set(DSL.field("bytes", Long::class.java), bytes)
        .where(DSL.field("id").eq(id))
        .execute()
    }
  }

  private fun progressUpdate(id: String, done: Int, failed: Int, total: Int, states: String, bytes: Long) {
    if (id in cancelRequested) throw java.util.concurrent.CancellationException("已取消")
    runCatching {
      var q =
        dsl
          .update(t)
          .set(DSL.field("done_pages", Int::class.java), done)
          .set(DSL.field("failed_pages", Int::class.java), failed)
          .set(DSL.field("page_states", String::class.java), states)
          // 2026-12-16：下载中实时字节（前端 MB/s / 字节 ETA），任务结束会被最终 bytes 覆盖
          .set(DSL.field("bytes", Long::class.java), bytes)
      if (total > 0) q = q.set(DSL.field("pages", Int::class.java), total)
      q.where(DSL.field("id").eq(id)).execute()
    }
  }

  /**
   * 失败分类：前端据此分组、决定要不要重试。
   * 2026-12-16 细化：timeout / ssl / no_images / source_error / storage / db 从原来的「unknown/network」里拆出来；
   * 同时吃异常类名（有些异常 message 只有一句 "Connection refused" 甚至为空）。
   */
  private fun classifyError(msg: String?, type: String? = null): String {
    val m = ((msg ?: "") + " " + (type ?: "")).lowercase()
    return when {
      m.contains("403") || m.contains("401") || m.contains("登入") || m.contains("登录") ||
        m.contains("login") || m.contains("unauthorized") || m.contains("forbidden") ||
        m.contains("auth_fail") || m.contains("auth fail") || (m.contains("token") && (m.contains("expire") || m.contains("失效"))) -> "login_required"
      m.contains("429") || m.contains("too many") || m.contains("rate limit") ||
        m.contains("限流") || m.contains("频繁") -> "rate_limit"
      m.contains("404") || m.contains("not found") || m.contains("不存在") || m.contains("下架") ||
        m.contains("找不到") -> "not_found"
      m.contains("没有图片") || m.contains("没有取到图片") || m.contains("没有章节") || m.contains("合集没有章节") ||
        m.contains("没有有效页") || m.contains("没有可用图链") || m.contains("图片列表为空") -> "no_images"
      m.contains("ssl") || m.contains("handshake") || m.contains("pkix") || m.contains("certificate") ||
        m.contains("证书") || m.contains("tls") || m.contains("remote host terminated") -> "ssl"
      m.contains("connection is not available") || m.contains("postgres") || m.contains("jooq") ||
        m.contains("jdbc") || m.contains("hikari") -> "db"
      m.contains("timeout") || m.contains("timed out") || m.contains("超时") || m.contains("deadline") -> "timeout"
      m.contains("no space") || m.contains("disk") || m.contains("i/o error") || m.contains("read-only") ||
        m.contains("磁盘") || m.contains("permission denied") || m.contains("cd2") || m.contains("zip") ||
        m.contains("打包") -> "storage"
      m.contains("connection") || m.contains("reset") || m.contains("refused") || m.contains("connectexception") ||
        m.contains("unknownhost") || m.contains("nodename") || m.contains("unreachable") || m.contains("no route") ||
        m.contains("broken pipe") || m.contains("eof") || m.contains("socket") || m.contains("network") ||
        m.contains("没有可用域名") || m.contains("没有可用线路") || m.contains("502") || m.contains("503") ||
        m.contains("504") || m.contains("bad gateway") || m.contains("service unavailable") -> "network"
      m.contains("业务码") || m.contains("返回 code") || m.contains("返回非 json") || m.contains("握手失败") ||
        m.contains("http 5") || m.contains("status 5") || m.contains("http 4") -> "source_error"
      else -> "unknown"
    }
  }

  /** 队列统计：状态计数 + 失败按类型分组。 */
  fun stats(): Map<String, Any?> {
    val counts = mutableMapOf<String, Int>()
    dsl
      .select(DSL.field("state", String::class.java), DSL.count())
      .from(t)
      .groupBy(DSL.field("state"))
      .fetch()
      .forEach { counts[it.value1() ?: "Unknown"] = (it.value2() as Number).toInt() }
    val byKind = mutableMapOf<String, Int>()
    dsl
      .select(DSL.field("error_kind", String::class.java), DSL.count())
      .from(t)
      .where(DSL.field("state").eq("Failed"))
      .groupBy(DSL.field("error_kind"))
      .fetch()
      .forEach { byKind[it.value1()?.takeIf { k -> k.isNotBlank() } ?: "unknown"] = (it.value2() as Number).toInt() }
    // CUSTOM FORK 2026-12-13：近 24 小时完成数（Done 行会被清理，看窗口比看总数有意义）
    val since = LocalDateTime.now(ZoneOffset.UTC).minusHours(24)
    val done24h =
      dsl
        .select(DSL.count())
        .from(t)
        .where(DSL.field("state").eq("Done").and(DSL.field("finished_at").ge(since)))
        .fetchOne(0, Int::class.java) ?: 0
    return mapOf(
      "paused" to paused.get(),
      "done24h" to done24h,
      "running" to (counts["Running"] ?: 0),
      "queued" to (counts["Queued"] ?: 0),
      "done" to (counts["Done"] ?: 0),
      "failed" to (counts["Failed"] ?: 0),
      "cancelled" to (counts["Cancelled"] ?: 0),
      "byErrorKind" to byKind,
    )
  }

  /** 分页列表：state 为空时返回全部（运行中优先）。 */
  fun page(state: String?, limit: Int, offset: Int): Map<String, Any?> {
    val cond = if (state.isNullOrBlank()) DSL.noCondition() else DSL.field("state").eq(state)
    val runningFirst = DSL.case_().`when`(DSL.field("state").eq("Running"), 0).otherwise(1)
    val rows =
      dsl
        .select()
        .from(t)
        .where(cond)
        .orderBy(runningFirst.asc(), DSL.field("created_at").desc())
        .limit(limit.coerceIn(1, 200))
        .offset(offset.coerceAtLeast(0))
        .fetch()
        .map { it.toJob() }
    val titles = runCatching { titlesFor(rows) }.getOrDefault(emptyMap())
    val withTitles = rows.map {
      val meta = titles["${it.sourceId}\u0000${it.targetId}"]
      it.copy(title = it.title ?: meta)
    }
    val total = dsl.select(DSL.count()).from(t).where(cond).fetchOne(0, Int::class.java) ?: 0
    return mapOf("items" to withTitles, "total" to total)
  }

  /** 批量重试：按 id 列表或按失败类型。 */
  fun retryBatch(ids: List<String> = emptyList(), errorKind: String? = null): Int {
    val targetIds =
      if (ids.isNotEmpty()) ids
      else
        dsl
          .select(DSL.field("id", String::class.java))
          .from(t)
          .where(
            DSL.field("state").eq("Failed").and(
              when {
                errorKind.isNullOrBlank() -> DSL.noCondition()
                // stats() 把 error_kind 为 NULL/空 的也归到 "unknown" 组；重试该组时必须一起匹配
                errorKind == "unknown" ->
                  DSL.field("error_kind").isNull
                    .or(DSL.field("error_kind").eq(""))
                    .or(DSL.field("error_kind").eq("unknown"))
                else -> DSL.field("error_kind").eq(errorKind)
              },
            ),
          )
          .limit(200)
          .fetch()
          .map { it.value1() }
    var n = 0
    targetIds.forEach { if (retry(it)) n++ }
    return n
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
      update(id, State.Running, startedAt = LocalDateTime.now(java.time.ZoneOffset.UTC))
      try {
      // 系列任务是「多章」，页级进度会串台；先只给单本任务上报
      // 2026-12-15：逐页回调原来每页写一次库（每页还带整串 page_states，O(n) 增长）。
      // 节流为最多 400ms 一次 + 末页强制写；取消检查保持在每次回调上。
      val onProgress: ((Int, Int, Int, String, Long) -> Unit)? =
        if (job.kind == "series") null else throttledProgress(id)
      if (job.kind == "series") {
        // 系列任务：done_pages 记「已完成章节数」，pages 记章节总数
        var lastEmit = 0L
        val onChapter: (Int, Int) -> Unit = { done, total ->
          val now = System.currentTimeMillis()
          if (now - lastEmit >= 1000 || done == total) {
            lastEmit = now
            runCatching {
              dsl
                .update(t)
                .set(DSL.field("done_pages", Int::class.java), done)
                .set(DSL.field("pages", Int::class.java), total)
                .where(DSL.field("id").eq(id))
                .execute()
            }
          }
        }
        // 系列任务：页级进度回调只用来更新实时 bytes（done_pages/pages 由 onChapter 维护）
        val seriesByteProgress: (Int, Int, Int, String, Long) -> Unit = { _, _, _, _, b -> byteUpdate(id, b) }
        val result =
          executor.fetchSeries(
            job.sourceId,
            job.targetId,
            progress = seriesByteProgress,
            onChapter = onChapter,
            isCancelled = { id in cancelRequested },
          )
        val failureMsg = result.failures.joinToString("; ").takeIf { it.isNotBlank() }
        update(
          id,
          if (result.failures.isEmpty()) State.Done else State.Failed,
          message = failureMsg,
          pages = result.chapters,
          bytes = result.bytes,
          path = result.paths.firstOrNull(),
          finishedAt = LocalDateTime.now(java.time.ZoneOffset.UTC),
          // 2026-12-15：系列任务有失败章节时原来没写 error_kind → 统计归到 unknown、重试分组查不到
          errorKind = failureMsg?.let { classifyError(it) },
        )
      } else {
        val result =
          executor.fetch(job.sourceId, job.targetId, job.chapterId, emptyList(), onProgress, isCancelled = { id in cancelRequested })
        update(
          id,
          State.Done,
          message = result.registered,
          pages = result.pages,
          bytes = result.bytes,
          path = result.path,
          finishedAt = LocalDateTime.now(java.time.ZoneOffset.UTC),
        )
      }
      } catch (e: org.gotson.komga.download.SkipDownloadException) {
        // 2026-12-16：源站缺号/下架 → 不算失败，直接移除任务记录
        logger.info("下载任务跳过（不存在/已下架） {}: {}", id, e.message)
        runCatching { dsl.deleteFrom(t).where(DSL.field("id").eq(id)).execute() }
      } catch (e: java.util.concurrent.CancellationException) {
        logger.info("下载任务已取消 {}", id)
        update(
          id,
          State.Cancelled,
          message = "已取消",
          finishedAt = LocalDateTime.now(java.time.ZoneOffset.UTC),
        )
      } catch (e: Exception) {
        logger.warn("下载任务失败 {}: {}", id, e.message)
        update(
          id,
          State.Failed,
          message = e.message ?: e.javaClass.simpleName,
          finishedAt = LocalDateTime.now(java.time.ZoneOffset.UTC),
          errorKind = classifyError(e.message, e.javaClass.simpleName),
        )
      }
    } finally {
      cancelRequested.remove(id)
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
    errorKind: String? = null,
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
    // 成功时清空、失败时写入分类
    q = q.set(DSL.field("error_kind", String::class.java), errorKind)
    q.where(DSL.field("id").eq(id)).execute()
  }

  private fun org.jooq.Record.toJob(): Job {
    fun s(name: String) = get(DSL.field(name), String::class.java)
    fun ldt(name: String) = get(DSL.field(name), LocalDateTime::class.java)?.toInstant(java.time.ZoneOffset.UTC)
    return Job(
      id = s("id") ?: "",
      kind = s("kind") ?: "oneshot",
      sourceId = s("source_id") ?: "",
      targetId = s("target_id") ?: "",
      chapterId = s("chapter_id"),
      state = runCatching { State.valueOf(s("state") ?: "Queued") }.getOrDefault(State.Queued),
      message = s("message"),
      pages = get(DSL.field("pages"), Int::class.java) ?: 0,
      donePages = get(DSL.field("done_pages"), Int::class.java) ?: 0,
      failedPages = get(DSL.field("failed_pages"), Int::class.java) ?: 0,
      errorKind = s("error_kind"),
      pageStates = s("page_states"),
      bytes = get(DSL.field("bytes"), Long::class.java) ?: 0,
      path = s("path"),
      title = s("title"),
      createdAt = ldt("created_at"),
      startedAt = ldt("started_at"),
      finishedAt = ldt("finished_at"),
    )
  }
}
