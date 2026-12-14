import { onMounted, onUnmounted, watch, type Ref } from 'vue'

export interface PollingOptions {
  /** 前台轮询间隔（毫秒）或动态取值函数，默认 5000 */
  interval?: number | (() => number)
  /** 页面隐藏时的间隔，默认 interval × 4（也可传函数） */
  hiddenInterval?: number | (() => number)
  /** 挂载后是否立即执行一次，默认 true */
  immediate?: boolean
  /** 是否启用；传入 ref 时按值开关，关闭期间不发请求 */
  enabled?: Ref<boolean>
}

/**
 * 统一的轮询器。
 *
 * 解决三个历史问题：
 *  - `setInterval` 在请求慢于间隔时会叠加并发 → 这里用递归 setTimeout + in-flight 标志；
 *  - 页面切到后台仍在打接口 → 隐藏时降频，切回前台立即刷新；
 *  - 组件卸载忘清定时器 → 统一在 onUnmounted 清理。
 *
 * 回调里的异常由调用方处理（这里只保证不会中断轮询）。
 */
export function usePolling(fn: () => Promise<void> | void, opts: PollingOptions = {}) {
  const baseInterval = () => (typeof opts.interval === 'function' ? opts.interval() : (opts.interval ?? 5000))
  const hiddenInterval = () =>
    typeof opts.hiddenInterval === 'function'
      ? opts.hiddenInterval()
      : (typeof opts.hiddenInterval === 'number' ? opts.hiddenInterval : baseInterval() * 4)
  let timer: ReturnType<typeof setTimeout> | undefined
  let running = false
  let disposed = false

  const enabled = () => !opts.enabled || opts.enabled.value
  const delay = () =>
    typeof document !== 'undefined' && document.visibilityState === 'hidden' ? hiddenInterval() : baseInterval()

  function clear() {
    if (timer) {
      clearTimeout(timer)
      timer = undefined
    }
  }

  function schedule() {
    if (disposed || !enabled()) return
    clear()
    timer = setTimeout(tick, delay())
  }

  async function tick() {
    if (disposed) return
    if (!enabled()) {
      schedule()
      return
    }
    if (!running) {
      running = true
      try {
        await fn()
      } catch {
        // 调用方自行处理错误（保留旧数据 / 标记 stale）
      } finally {
        running = false
      }
    }
    schedule()
  }

  function onVisibility() {
    if (disposed || !enabled()) return
    if (document.visibilityState === 'visible') {
      clear()
      void tick()
    } else {
      schedule()
    }
  }

  onMounted(() => {
    document.addEventListener('visibilitychange', onVisibility)
    if (opts.immediate === false) schedule()
    else void tick()
  })

  onUnmounted(() => {
    disposed = true
    clear()
    document.removeEventListener('visibilitychange', onVisibility)
  })

  if (opts.enabled) {
    watch(opts.enabled, (on) => {
      if (on) {
        clear()
        void tick()
      } else {
        clear()
      }
    })
  }

  return {
    /** 立即刷新一次（不影响轮询节奏） */
    refresh: () => void tick(),
    stop: () => {
      disposed = true
      clear()
    },
  }
}
