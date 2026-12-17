import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { apiJson, DOWNLOAD_API, type Job } from '@/functions/download'

/**
 * 下载队列的全局状态。
 *
 * 为什么是 store：
 *  - 以前每个页面各自 `useDownloadQueue()` 轮询，切页重复拉、搜索页入队后队列角标不刷新；
 *  - 这里维护**单例轮询**，按订阅者数量（acquire/release）启停：多个页面同时用也只跑一条定时器；
 *  - 页面可见性由内部处理（隐藏降频 4 倍），失败保留旧数据并标记 stale。
 */
export interface UploadPendingItem {
  rel: string
  size: number
  state: string
  attempts: number
  updatedAt: number
}

export interface QueueStats {
  running: number
  queued: number
  done: number
  failed: number
  cancelled: number
  paused?: boolean
  done24h?: number
  byErrorKind: Record<string, number>
}

export interface IntegrityStatus {
  updatedAt?: number
  checked: number
  missingCount: number
  corruptCount: number
}

export interface UploadStatus {
  updatedAt?: number
  counts: Record<string, number>
  pending: UploadPendingItem[]
  cd2UploadCount?: number
  uploadPaused?: boolean
}

export const useDownloadStore = defineStore('download', () => {
  const jobs = ref<Job[]>([])
  const throughput = ref(0)
  const avgBookBytes = ref(30 * 1048576)
  const stale = ref(false)
  const lastSuccessAt = ref<number | null>(null)
  const initialLoaded = ref(false)
  const uploadStatus = ref<UploadStatus>({ counts: {}, pending: [] })
  const queueStats = ref<QueueStats | null>(null)
  const speeds = ref<Record<string, number>>({})
  /** 实时字节速度（bytes/s），由两次轮询的 bytes 差分得到 */
  const byteSpeeds = ref<Record<string, number>>({})
  let prevSample: Record<string, { done: number; bytes: number; ts: number }> = {}
  const integrityStatus = ref<IntegrityStatus>({ checked: 0, missingCount: 0, corruptCount: 0 })

  let lastDoneBytes = 0
  let lastTs = 0
  let lastSlowAt = 0
  let timer: ReturnType<typeof setTimeout> | undefined
  let subscribers = 0
  let running = false

  const stats = computed(() => ({
    running: jobs.value.filter((j) => j.state === 'Running').length,
    queued: jobs.value.filter((j) => j.state === 'Queued').length,
    done: jobs.value.filter((j) => j.state === 'Done').length,
    failed: jobs.value.filter((j) => j.state === 'Failed').length,
  }))

  const remainingText = computed(() => {
    if (!stats.value.queued) return '队列已清空'
    if (throughput.value <= 0) return '估算中…'
    const bytes = stats.value.queued * avgBookBytes.value
    const seconds = bytes / (throughput.value * 1048576)
    const h = Math.floor(seconds / 3600)
    const m = Math.round((seconds % 3600) / 60)
    return `剩余 ≈ ${h ? h + 'h ' : ''}${m}m`
  })

  function updateMetrics(list: Job[]) {
    const done = list.filter((j) => j.state === 'Done')
    const doneBytes = done.reduce((s, j) => s + (j.bytes || 0), 0)
    if (done.length) avgBookBytes.value = doneBytes / done.length
    const now = Date.now()
    if (lastTs && doneBytes >= lastDoneBytes) {
      const dt = (now - lastTs) / 1000
      if (dt > 0) {
        const instant = (doneBytes - lastDoneBytes) / 1048576 / dt
        throughput.value = throughput.value ? throughput.value * 0.6 + instant * 0.4 : instant
      }
    }
    lastDoneBytes = doneBytes
    lastTs = now
  }

  async function loadStats() {
    try {
      queueStats.value = await apiJson<QueueStats>(`${DOWNLOAD_API}/queue/stats`)
    } catch {
      // 统计失败时保留旧值
    }
  }

  async function retryByKind(kind: string) {
    await apiJson(`${DOWNLOAD_API}/queue/retry-batch?errorKind=${encodeURIComponent(kind)}`, {
      method: 'POST',
    })
    await Promise.all([loadQueue(), loadStats()])
  }

  async function loadUploadStatus() {
    try {
      uploadStatus.value = await apiJson<UploadStatus>(`${DOWNLOAD_API}/upload-status`)
    } catch {
      // 看门狗未运行时保持旧值
    }
  }

  async function loadIntegrityStatus() {
    try {
      integrityStatus.value = await apiJson<IntegrityStatus>(`${DOWNLOAD_API}/integrity-status`)
    } catch {
      // 巡检未运行时保持旧值
    }
  }

  async function loadQueue() {
    try {
      jobs.value = await apiJson<Job[]>(`${DOWNLOAD_API}/queue`)
      updateMetrics(jobs.value)
      sampleSpeeds()
      lastSuccessAt.value = Date.now()
      stale.value = false
    } catch {
      // 保留旧数据，只标记 stale；首次加载由页面自己显示错误态
      if (lastSuccessAt.value) stale.value = true
    }
  }

  /** 队列总览：一次请求拿 stats + 最近任务（轮询 tick 用这个，替代原来并发的 2 个请求） */
  async function loadOverview() {
    try {
      const d = await apiJson<{ stats: QueueStats; jobs: Job[] }>(
        `${DOWNLOAD_API}/queue/overview?limit=100`,
      )
      queueStats.value = d.stats
      jobs.value = d.jobs
      updateMetrics(jobs.value)
      sampleSpeeds()
      lastSuccessAt.value = Date.now()
      stale.value = false
    } catch {
      if (lastSuccessAt.value) stale.value = true
    }
  }

  async function retry(job: Job) {
    await fetch(`${DOWNLOAD_API}/queue/${job.id}/retry`, { method: 'POST', credentials: 'same-origin' })
    await loadQueue()
  }

  async function retryMany(ids: string[]) {
    if (!ids.length) return 0
    // 一次请求批量重试，别再逐条打
    const res = await apiJson<{ retried: number }>(
      `${DOWNLOAD_API}/queue/retry-batch?ids=${encodeURIComponent(ids.join(','))}`,
      { method: 'POST' },
    )
    await loadQueue()
    return res.retried ?? ids.length
  }

  async function setQueuePaused(paused: boolean) {
    await apiJson(`${DOWNLOAD_API}/queue/${paused ? 'pause' : 'resume'}`, { method: 'POST' })
    await loadStats()
  }

  async function cancel(job: Job) {
    await fetch(`${DOWNLOAD_API}/queue/${job.id}/cancel`, { method: 'POST', credentials: 'same-origin' })
    await loadQueue()
  }

  async function cleanup(state: string) {
    const res = await fetch(`${DOWNLOAD_API}/queue/cleanup?state=${encodeURIComponent(state)}`, {
      method: 'POST',
      credentials: 'same-origin',
    })
    const data = (await res.json()) as { deleted?: number }
    await loadQueue()
    return data.deleted ?? 0
  }

  // ── 单例轮询（按订阅者引用计数） ──────────────────────
  /** 有活干就 5 秒一轮，空闲降到 30 秒；页面隐藏再降。 */
  function delay() {
    const hidden = typeof document !== 'undefined' && document.visibilityState === 'hidden'
    if (hidden) return 60000
    const s = queueStats.value
    const active = s
      ? s.running + s.queued > 0
      : jobs.value.some((j) => j.state === 'Running' || j.state === 'Queued')
    return active ? 5000 : 30000
  }

  /** 用两次轮询的 done_pages / bytes 差分算速度（页或章/秒、bytes/s），不额外打接口。 */
  function sampleSpeeds() {
    const now = Date.now()
    const next: Record<string, { done: number; bytes: number; ts: number }> = {}
    const out: Record<string, number> = {}
    const outBytes: Record<string, number> = {}
    for (const j of jobs.value) {
      if (j.state !== 'Running') continue
      const prev = prevSample[j.id]
      if (prev && now > prev.ts) {
        const dt = (now - prev.ts) / 1000
        out[j.id] = Math.max(0, (j.donePages ?? 0) - prev.done) / dt
        outBytes[j.id] = Math.max(0, (j.bytes ?? 0) - prev.bytes) / dt
      }
      next[j.id] = { done: j.donePages ?? 0, bytes: j.bytes ?? 0, ts: now }
    }
    prevSample = next
    speeds.value = out
    byteSpeeds.value = outBytes
  }

  function schedule() {
    if (timer) clearTimeout(timer)
    if (!subscribers) return
    timer = setTimeout(tick, delay())
  }

  async function tick() {
    if (!subscribers) return
    if (!running) {
      running = true
      try {
        const tasks: Promise<unknown>[] = [loadOverview()]
        // upload-status / integrity-status 变化慢（上传器周期轮询、完整性巡检 4:20 一次），
        // 30s 刷一次就够，别跟队列的 5s 一起打 4 个接口
        if (Date.now() - lastSlowAt >= 30000) {
          lastSlowAt = Date.now()
          tasks.push(loadUploadStatus(), loadIntegrityStatus())
        }
        await Promise.all(tasks)
      } finally {
        initialLoaded.value = true
        running = false
      }
    }
    schedule()
  }

  function onVisibility() {
    if (subscribers && document.visibilityState === 'visible') {
      if (timer) clearTimeout(timer)
      void tick()
    }
  }

  function acquire() {
    subscribers += 1
    if (subscribers === 1) {
      document.addEventListener('visibilitychange', onVisibility)
      void tick()
    }
  }

  function release() {
    subscribers = Math.max(0, subscribers - 1)
    if (subscribers === 0) {
      document.removeEventListener('visibilitychange', onVisibility)
      if (timer) clearTimeout(timer)
      timer = undefined
    }
  }

  return {
    jobs,
    uploadStatus,
    queueStats,
    speeds,
    byteSpeeds,
    retryByKind,
    integrityStatus,
    stats,
    throughput,
    remainingText,
    stale,
    lastSuccessAt,
    initialLoaded,
    loadQueue,
    loadOverview,
    retry,
    retryMany,
    setQueuePaused,
    cancel,
    cleanup,
    acquire,
    release,
  }
})
