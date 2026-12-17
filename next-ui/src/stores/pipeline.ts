import { ref } from 'vue'
import { defineStore } from 'pinia'
import { apiJson } from '@/functions/api'

export interface PipelineSummary {
  generatedAt?: number
  media?: Record<string, number> | null
  coverTasks?: Record<string, number> | null
  tagTasks?: Record<string, number> | null
  coverKeys?: number | null
  archiveFiles?: number | null
  queue?: Record<string, any> | null
  tasks?: Record<string, number> | null
  upload?: Record<string, any> | null
  integrity?: Record<string, any> | null
  integrityPatrol?: Record<string, any> | null
  migration?: Record<string, number> | null
  recentJobs?: Array<Record<string, any>> | null
}

/** 流水线状态单例：顶栏胶囊与 /pipeline 共用同一份数据与轮询。 */
export const usePipelineStore = defineStore('pipeline', () => {
  const summary = ref<PipelineSummary | null>(null)
  const loading = ref(false)
  const error = ref(false)
  const stale = ref(false)
  const lastSuccessAt = ref<number | null>(null)
  let subscribers = 0
  let timer: ReturnType<typeof setInterval> | null = null

  async function load() {
    loading.value = true
    try {
      summary.value = await apiJson<PipelineSummary>('/api/v1/pipeline/summary')
      error.value = false
      stale.value = false
      lastSuccessAt.value = Date.now()
    } catch {
      if (summary.value) stale.value = true
      else error.value = true
    } finally {
      loading.value = false
    }
  }

  function start() {
    if (timer) return
    timer = setInterval(() => {
      if (typeof document !== 'undefined' && document.visibilityState === 'hidden') return
      void load()
    }, 30000)
  }

  function stop() {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
  }

  function acquire() {
    if (subscribers++ === 0) {
      void load()
      start()
    }
  }

  function release() {
    if (--subscribers <= 0) {
      subscribers = 0
      stop()
    }
  }

  return { summary, loading, error, stale, lastSuccessAt, load, acquire, release }
})
