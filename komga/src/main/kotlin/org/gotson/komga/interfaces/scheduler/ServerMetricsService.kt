package org.gotson.komga.interfaces.scheduler

import io.micrometer.core.instrument.MeterRegistry
import org.jooq.DSLContext
import org.jooq.SQLDialect
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.lang.management.ManagementFactory
import java.nio.file.FileStore
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * CUSTOM FORK 2026-12-11：服务器性能指标采集。
 *
 * 给 `/server/metrics` 页面提供「系统 / 库 / 下载 / JVM」的当前值与 1 小时趋势。
 *
 *  - 纯内存环形缓冲（240 点 × 15s = 1 小时），不落库，重启清空；
 *  - 每项独立 try/catch，单项失败为 null，不影响整页；
 *  - 库规模用 `pg_class.reltuples` 近似（41 万行 count(*) 太贵），SQLite 回退精确计数；
 *  - /content 可能是 CloudFS FUSE，磁盘 stat 用独立线程 + 2s 超时 + 5min 缓存。
 */
@Service
@Profile("!test")
class ServerMetricsService(
  private val dsl: DSLContext,
  private val meterRegistry: MeterRegistry,
) {
  private val logger = LoggerFactory.getLogger(javaClass)

  private data class Sample(val ts: Long, val values: Map<String, Double>)

  private val samples = ArrayDeque<Sample>()
  private val maxSamples = 240

  private val contentRoot: Path = Path.of(System.getenv("KOMGA_CONTENT_ROOT") ?: "/content")
  private val diskExecutor =
    Executors.newSingleThreadExecutor { r -> Thread(r, "komga-metrics-disk").apply { isDaemon = true } }
  private val diskCacheTs = AtomicLong(0)
  private val diskCacheTtlMs = 5 * 60 * 1000L
  @Volatile private var cachedFree: Double? = null
  @Volatile private var cachedTotal: Double? = null

  @Scheduled(fixedDelay = 15_000, initialDelay = 15_000)
  fun sample() {
    val values = mutableMapOf<String, Double>()
    fun put(key: String, fn: () -> Double?) {
      runCatching { fn()?.let { v -> if (!v.isNaN() && !v.isInfinite()) values[key] = v } }
        .onFailure { logger.debug("指标 {} 采集失败: {}", key, it.message) }
    }

    // 系统
    put("cpu") { gauge("process.cpu.usage")?.times(100) }
    put("load1m") { gauge("system.load.average.1m") }
    put("memUsed") { containerMem()?.first?.div(1048576.0) }
    put("memTotal") { containerMem()?.second?.div(1048576.0) }
    put("diskFree") { disk()?.first }
    put("diskTotal") { disk()?.second }

    // JVM
    // 堆是多个内存池（Eden/Old/...）之和，不能只取第一个 gauge
    put("heapUsed") { gaugesSum("jvm.memory.used", "area" to "heap")?.div(1048576.0) }
    put("heapMax") { gaugesSum("jvm.memory.max", "area" to "heap")?.div(1048576.0) }
    put("threads") { gauge("jvm.threads.live") }
    put("uptime") { gauge("process.uptime") }
    put("gcCount") { timerCount("jvm.gc.pause") }
    put("gcTimeMs") { timerTotalMs("jvm.gc.pause") }

    // 库（近似）
    put("books") { tableCount("book")?.toDouble() }
    put("series") { tableCount("series")?.toDouble() }
    put("dbSize") { scalarLong("select pg_database_size(current_database())")?.div(1048576.0) }
    put("booksAdded24h") {
      // 列里存的是 UTC 的 timestamp，now() 是 timestamptz（会话时区 +08），必须显式换成 UTC 再比
      scalarLong("select count(*) from book where created_date > (now() at time zone 'UTC') - interval '24 hours'")?.toDouble()
    }

    // 下载
    put("dlRunning") { scalarLong("select count(*) from download_job where state = 'Running'")?.toDouble() }
    put("dlQueued") { scalarLong("select count(*) from download_job where state = 'Queued'")?.toDouble() }
    put("dlFailed") {
      scalarLong("select count(*) from download_job where state in ('Failed','Cancelled')")?.toDouble()
    }
    put("dlFailed24h") {
      scalarLong(
        "select count(*) from download_job where state = 'Failed' and finished_at > (now() at time zone 'UTC') - interval '24 hours'",
      )?.toDouble()
    }
    put("dlDone24h") {
      scalarLong("select count(*) from download_job where state = 'Done' and finished_at > (now() at time zone 'UTC') - interval '24 hours'")?.toDouble()
    }
    put("dlBytes24h") {
      scalarLong(
        "select coalesce(sum(bytes),0) from download_job where state = 'Done' and finished_at > (now() at time zone 'UTC') - interval '24 hours'",
      )?.div(1073741824.0)
    }

    synchronized(samples) {
      samples.addLast(Sample(System.currentTimeMillis(), values))
      while (samples.size > maxSamples) samples.removeFirst()
    }
  }

  fun snapshot(): Map<String, Any?> {
    val last: Sample?
    val series: Map<String, List<Double>>
    synchronized(samples) {
      last = samples.lastOrNull()
      val keys = samples.flatMap { it.values.keys }.toSet()
      series = keys.associateWith { k -> samples.mapNotNull { it.values[k] } }
    }
    return mapOf(
      "sampledAt" to last?.ts,
      "current" to (last?.values ?: emptyMap<String, Double>()),
      "series" to series,
    )
  }

  // ── 工具 ──────────────────────────────────────────────
  private val osBean: com.sun.management.OperatingSystemMXBean? =
    runCatching {
      ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
    }.getOrNull()

  private fun gauge(
    name: String,
    tag: Pair<String, String>? = null,
  ): Double? =
    runCatching {
      val search = if (tag != null) meterRegistry.find(name).tag(tag.first, tag.second) else meterRegistry.find(name)
      search.gauge()?.value()
    }.getOrNull()

  private fun gaugesSum(
    name: String,
    tag: Pair<String, String>,
  ): Double? =
    runCatching {
      meterRegistry.find(name).tag(tag.first, tag.second).gauges().sumOf { it.value() }
    }.getOrNull()

  /**
   * 容器内存：优先 cgroup v2。
   * 注意 memory.current 含 page cache，直接用会显示成「接近上限」；
   * 这里优先取 memory.stat 的 anon（真实进程占用），退回 current - inactive_file。
   */
  private fun containerMem(): Pair<Double, Double>? {
    val maxRaw = runCatching { java.nio.file.Files.readString(Path.of("/sys/fs/cgroup/memory.max")).trim() }.getOrNull()
    val max = maxRaw?.takeIf { it != "max" }?.toDoubleOrNull()
    if (max != null && max > 0) {
      val stats = runCatching { java.nio.file.Files.readAllLines(Path.of("/sys/fs/cgroup/memory.stat")) }.getOrNull()
      val anon = stats?.firstOrNull { it.startsWith("anon ") }?.substringAfter(' ')?.trim()?.toDoubleOrNull()
      if (anon != null) return anon to max
      val cur = readFileLong("/sys/fs/cgroup/memory.current") ?: return null
      val inactive = stats?.firstOrNull { it.startsWith("inactive_file ") }?.substringAfter(' ')?.trim()?.toDoubleOrNull() ?: 0.0
      return (cur - inactive).coerceAtLeast(0.0) to max
    }
    return osBean?.let { (it.totalMemorySize - it.freeMemorySize).toDouble() to it.totalMemorySize.toDouble() }
  }

  private fun readFileLong(path: String): Double? =
    runCatching { java.nio.file.Files.readString(Path.of(path)).trim().toDouble() }.getOrNull()

  private fun timers(name: String) =
    runCatching { meterRegistry.find(name).timers() }.getOrElse { emptyList() }

  private fun timerCount(name: String): Double? =
    runCatching { timers(name).sumOf { it.count().toDouble() } }.getOrNull()

  private fun timerTotalMs(name: String): Double? =
    runCatching { timers(name).sumOf { it.totalTime(TimeUnit.MILLISECONDS) } }.getOrNull()

  /** PostgreSQL 用 reltuples 近似；其它方言回退 count(*)。 */
  private fun tableCount(table: String): Long? =
    runCatching {
      if (dsl.dialect() == SQLDialect.POSTGRES) {
        val v =
          dsl
            .resultQuery("select reltuples::bigint from pg_class where relname = ?", table)
            .fetchOne()
            ?.get(0, java.lang.Long::class.java)
            ?.toLong()
        if (v != null && v > 0) v else exactCount(table)
      } else {
        exactCount(table)
      }
    }.getOrNull()

  private fun exactCount(table: String): Long =
    dsl.resultQuery("select count(*) from $table").fetchOne()?.get(0, java.lang.Long::class.java)?.toLong() ?: 0L

  private fun scalarLong(sql: String): Long? =
    runCatching { dsl.resultQuery(sql).fetchOne()?.get(0, java.lang.Long::class.java)?.toLong() }.getOrNull()

  /** 返回 (可用 GB, 总量 GB)；失败时返回缓存。 */
  private fun disk(): Pair<Double, Double>? {
    val now = System.currentTimeMillis()
    if (now - diskCacheTs.get() < diskCacheTtlMs && cachedFree != null) {
      return cachedFree!! to (cachedTotal ?: 0.0)
    }
    return runCatching {
      val future = diskExecutor.submit<Pair<Double, Double>?> {
        val store: FileStore = Files.getFileStore(contentRoot)
        store.usableSpace / 1073741824.0 to store.totalSpace / 1073741824.0
      }
      val result = future.get(2, TimeUnit.SECONDS)
      if (result != null) {
        cachedFree = result.first
        cachedTotal = result.second
        diskCacheTs.set(now)
      }
      result
    }.getOrElse {
      logger.debug("磁盘指标采样失败: {}", it.message)
      cachedFree?.let { f -> f to (cachedTotal ?: 0.0) }
    }
  }
}
