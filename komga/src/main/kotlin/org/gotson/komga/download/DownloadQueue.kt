package org.gotson.komga.download

import jakarta.annotation.PostConstruct
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 下载队列（M2）：单线程顺序执行，避免并发把源站惹毛。
 *
 * 状态在内存里（重启丢失），M3 再落 PG 表；接口与字段按将来落库的形状设计，
 * 换存储时前端不用改。
 */
@Service
class DownloadQueue(
  private val executor: DownloadExecutor,
) {
  private val logger = LoggerFactory.getLogger(javaClass)

  enum class State { Queued, Running, Done, Failed, Cancelled }

  data class Job(
    val id: String,
    val kind: String, // oneshot | series
    val sourceId: String,
    val targetId: String,
    val chapterId: String? = null,
    var state: State = State.Queued,
    var message: String? = null,
    var pages: Int = 0,
    var bytes: Long = 0,
    var path: String? = null,
    val createdAt: Instant = Instant.now(),
    var startedAt: Instant? = null,
    var finishedAt: Instant? = null,
  )

  private val jobs = ConcurrentHashMap<String, Job>()
  private val pending = LinkedBlockingQueue<String>()
  private val running = AtomicBoolean(true)
  private var worker: Thread? = null

  @PostConstruct
  fun start() {
    worker =
      Thread({
        while (running.get()) {
          val id = runCatching { pending.take() }.getOrNull() ?: continue
          val job = jobs[id] ?: continue
          if (job.state == State.Cancelled) continue
          runJob(job)
        }
      }, "komga-download-queue").apply {
        isDaemon = true
        start()
      }
  }

  @PreDestroy
  fun stop() {
    running.set(false)
    worker?.interrupt()
  }

  fun submit(
    kind: String,
    sourceId: String,
    targetId: String,
    chapterId: String? = null,
  ): Job {
    val job = Job(UUID.randomUUID().toString().substring(0, 8), kind, sourceId, targetId, chapterId)
    jobs[job.id] = job
    pending.put(job.id)
    return job
  }

  fun list(limit: Int = 50): List<Job> = jobs.values.sortedByDescending { it.createdAt }.take(limit)

  fun cancel(id: String): Boolean {
    val job = jobs[id] ?: return false
    if (job.state == State.Queued) {
      job.state = State.Cancelled
      job.finishedAt = Instant.now()
      return true
    }
    return false
  }

  private fun runJob(job: Job) {
    job.state = State.Running
    job.startedAt = Instant.now()
    try {
      if (job.kind == "series") {
        val result = executor.fetchSeries(job.sourceId, job.targetId)
        job.pages = result.chapters
        job.bytes = result.bytes
        job.path = result.paths.firstOrNull()
        job.state = if (result.failures.isEmpty()) State.Done else State.Failed
        job.message = result.failures.joinToString("; ").takeIf { it.isNotBlank() }
      } else {
        val result = executor.fetch(job.sourceId, job.targetId, job.chapterId)
        job.pages = result.pages
        job.bytes = result.bytes
        job.path = result.path
        job.state = State.Done
        job.message = result.registered
      }
    } catch (e: Exception) {
      logger.warn("下载任务失败 {}: {}", job.id, e.message)
      job.state = State.Failed
      job.message = e.message
    } finally {
      job.finishedAt = Instant.now()
    }
  }
}
