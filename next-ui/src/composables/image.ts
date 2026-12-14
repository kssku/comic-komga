// 同一个 URL 60s 内只预取一次：watchEffect 每次依赖更新都会重跑，
// 不确定去重会在数据刷新时重复 new Image（书详情/对比页最明显）
const prefetchedAt = new Map<string, number>()
export function useImagePrefetch(urls: MaybeRefOrGetter<string | string[] | undefined>) {
  const prefetchUrl = (url?: string) => {
    if (!url) return
    const now = Date.now()
    const last = prefetchedAt.get(url)
    if (last && now - last < 60_000) return
    prefetchedAt.set(url, now)

    const img = new Image()
    // Align credentials handling with your v-img requirement
    img.src = url
    img.decoding = 'async'
  }

  watchEffect(() => {
    const value = toValue(urls)
    if (!value) return

    const list = Array.isArray(value) ? value : [value]
    list.forEach(prefetchUrl)
  })
}
