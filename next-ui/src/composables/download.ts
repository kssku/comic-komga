import { onMounted, onUnmounted, ref } from 'vue'
import { storeToRefs } from 'pinia'
import { apiJson, DOWNLOAD_API } from '@/functions/download'
import { useDownloadStore } from '@/stores/download'

export {
  apiJson,
  DOWNLOAD_API,
  durationText,
  stateColor,
  stateLabel,
  truncate,
  type Doc,
  type Job,
} from '@/functions/download'

/**
 * 下载队列（store 单例）。
 *
 * 保留原有调用方式：`const { jobs, stats, retry } = useDownloadQueue()`
 * 内部委托给 Pinia store：多页面共享同一份数据，只在有组件挂载时轮询一次。
 * `pollMs` 参数保留是为了不破坏调用方，实际间隔由 store 统一控制（5s / 后台 20s）。
 */
// eslint-disable-next-line @typescript-eslint/no-unused-vars
export function useDownloadQueue(pollMs = 5000) {
  const store = useDownloadStore()

  onMounted(() => store.acquire())
  onUnmounted(() => store.release())

  const refs = storeToRefs(store)

  return {
    jobs: refs.jobs,
    uploadStatus: refs.uploadStatus,
    queueStats: refs.queueStats,
    speeds: refs.speeds,
    byteSpeeds: refs.byteSpeeds,
    retryByKind: store.retryByKind,
    integrityStatus: refs.integrityStatus,
    stats: refs.stats,
    throughput: refs.throughput,
    remainingText: refs.remainingText,
    stale: refs.stale,
    lastSuccessAt: refs.lastSuccessAt,
    initialLoaded: refs.initialLoaded,
    loadQueue: store.loadQueue,
    retry: store.retry,
    retryMany: store.retryMany,
    setQueuePaused: store.setQueuePaused,
    cancel: store.cancel,
    cleanup: store.cleanup,
  }
}

/** 运行参数（图片并发 / 任务并发），热修改 */
export function useDownloadTuning() {
  const images = ref(12)
  const workers = ref(3)
  const maxWorkers = ref(24)
  // 服务端「正在生效」的值：和滑块分开，才能显示「改了但没应用」
  const effectiveImages = ref<number | null>(null)
  const effectiveWorkers = ref<number | null>(null)
  const defaultImages = ref<number | null>(null)
  const defaultWorkers = ref<number | null>(null)

  async function load() {
    try {
      const d = await apiJson<{
        images: number
        workers: number
        maxWorkers: number
        defaultImages?: number
        defaultWorkers?: number
      }>(`${DOWNLOAD_API}/tuning`)
      images.value = d.images
      workers.value = d.workers
      maxWorkers.value = d.maxWorkers
      effectiveImages.value = d.images
      effectiveWorkers.value = d.workers
      defaultImages.value = d.defaultImages ?? null
      defaultWorkers.value = d.defaultWorkers ?? null
    } catch {
      // 忽略，保留默认值
    }
  }

  async function save() {
    const d = await apiJson<{ images: number; workers: number; maxWorkers: number }>(
      `${DOWNLOAD_API}/tuning?images=${images.value}&workers=${workers.value}`,
      { method: 'POST' },
    )
    // 服务端会 clamp，回填真实值
    images.value = d.images
    workers.value = d.workers
    effectiveImages.value = d.images
    effectiveWorkers.value = d.workers
    return d
  }

  const apply = save

  async function reset() {
    images.value = defaultImages.value ?? 12
    workers.value = defaultWorkers.value ?? 3
    await save()
  }

  return {
    images,
    workers,
    maxWorkers,
    effectiveImages,
    effectiveWorkers,
    defaultImages,
    defaultWorkers,
    load,
    save,
    apply,
    reset,
  }
}
