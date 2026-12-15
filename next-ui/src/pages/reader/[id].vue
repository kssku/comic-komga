<template>
  <div
    class="reader"
    :class="`reader--bg-${settings.bg}`"
    @click.self="onBackdropClick"
  >
    <!-- 顶栏 -->
    <header class="reader-bar" :class="{ 'reader-bar--hidden': !barVisible }">
      <v-btn
        icon="i-mdi:arrow-left"
        variant="text"
        density="compact"
        color="white"
        aria-label="退出阅读"
        @click="exitReader"
      />
      <div class="reader-title">{{ title }}</div>
      <div class="reader-counter">{{ currentPage }} / {{ pageCount }}</div>
      <v-spacer />
      <v-btn
        v-if="prevBook"
        icon="i-mdi:skip-previous"
        variant="text"
        density="compact"
        color="white"
        title="上一本"
        @click="goPrevBook"
      />
      <v-btn
        v-if="nextBook"
        icon="i-mdi:skip-next"
        variant="text"
        density="compact"
        color="white"
        title="下一本"
        @click="goNextBook"
      />
      <v-btn
        v-if="settings.mode !== 'scroll'"
        icon="i-mdi:magnify-minus-outline"
        variant="text"
        density="compact"
        color="white"
        title="缩小"
        @click="zoomOut"
      />
      <v-chip
        v-if="settings.mode !== 'scroll'"
        size="x-small"
        variant="tonal"
        color="white"
        class="reader-zoom-chip"
        @click="resetZoom"
      >
        {{ Math.round(zoom * 100) }}%
      </v-chip>
      <v-btn
        v-if="settings.mode !== 'scroll'"
        icon="i-mdi:magnify-plus-outline"
        variant="text"
        density="compact"
        color="white"
        title="放大"
        @click="zoomIn"
      />
      <v-btn
        icon="i-mdi:view-carousel-outline"
        variant="text"
        density="compact"
        color="white"
        title="页面缩略图"
        @click="toggleThumbs"
      />
      <v-btn
        icon="i-mdi:tune-variant"
        variant="text"
        density="compact"
        color="white"
        title="阅读设置"
        @click="toggleSettings"
      />
      <v-btn
        :icon="isFullscreen ? 'i-mdi:fullscreen-exit' : 'i-mdi:fullscreen'"
        variant="text"
        density="compact"
        color="white"
        title="全屏"
        @click="toggleFullscreen"
      />
    </header>

    <!-- 页码滑块（顶栏显示时） -->
    <div
      v-show="barVisible && pageCount > 1"
      class="reader-slider"
    >
      <input
        v-model.number="sliderPage"
        type="range"
        min="1"
        :max="pageCount"
        @change="onSlider"
      />
    </div>

    <!-- 设置面板 -->
    <div
      v-if="settingsOpen"
      class="reader-settings"
      @click.stop
    >
      <div class="rs-row">
        <span class="rs-label">阅读模式</span>
        <v-btn-toggle
          v-model="settings.mode"
          density="compact"
          mandatory
          divided
        >
          <v-btn value="scroll" size="small">滚动</v-btn>
          <v-btn value="single" size="small">单页</v-btn>
          <v-btn value="double" size="small">双页</v-btn>
        </v-btn-toggle>
      </div>
      <div class="rs-row">
        <span class="rs-label">适配</span>
        <v-btn-toggle
          v-model="settings.fit"
          density="compact"
          mandatory
          divided
        >
          <v-btn value="width" size="small">宽</v-btn>
          <v-btn value="height" size="small">高</v-btn>
          <v-btn value="original" size="small">原图</v-btn>
        </v-btn-toggle>
      </div>
      <div class="rs-row">
        <span class="rs-label">背景</span>
        <v-btn-toggle
          v-model="settings.bg"
          density="compact"
          mandatory
          divided
        >
          <v-btn value="black" size="small">黑</v-btn>
          <v-btn value="gray" size="small">灰</v-btn>
          <v-btn value="white" size="small">白</v-btn>
        </v-btn-toggle>
      </div>
      <div class="rs-row">
        <span class="rs-label">从右到左阅读（单页/双页）</span>
        <v-switch
          v-model="settings.rtl"
          color="primary"
          density="compact"
          hide-details
        />
      </div>
      <div class="rs-row">
        <span class="rs-label">双页：封面单独显示</span>
        <v-switch
          v-model="settings.coverOffset"
          color="primary"
          density="compact"
          hide-details
        />
      </div>
      <div class="rs-row">
        <span class="rs-label">读完自动下一本</span>
        <v-switch
          v-model="settings.autoNext"
          color="primary"
          density="compact"
          hide-details
        />
      </div>
      <div class="rs-row rs-row--hint">
        快捷键：←/→ 翻页 · 空格 下一页 · PageUp/PageDown · Home/End · + / - / 0 缩放 · Esc 退出
      </div>
      <div class="rs-row">
        <a
          :href="classicUrl"
          target="_blank"
          class="rs-link"
        >用经典阅读器打开</a>
        <v-btn
          size="small"
          variant="text"
          @click="settingsOpen = false"
        >
          关闭
        </v-btn>
      </div>
    </div>

    <!-- 缩略图面板 -->
    <aside
      v-if="thumbOpen"
      class="reader-thumbs"
      @click.stop
    >
      <div class="reader-thumbs-head">
        页面缩略图
        <v-btn
          icon="i-mdi:close"
          size="small"
          variant="text"
          color="white"
          @click="thumbOpen = false"
        />
      </div>
      <div class="reader-thumbs-grid">
        <button
          v-for="n in pageCount"
          :key="n"
          class="reader-thumb"
          :class="{ 'reader-thumb--active': n === currentPage }"
          @click="jumpFromThumb(n)"
        >
          <img
            :src="`${pageUrl(n)}/thumbnail`"
            loading="lazy"
            alt=""
          />
          <span>{{ n }}</span>
        </button>
      </div>
    </aside>

    <!-- 顶栏隐藏时的呼出热区 -->
    <div
      v-if="!barVisible"
      class="reader-hotspot"
      @click="barVisible = true"
    />

    <div
      v-if="error"
      class="reader-center"
    >
      <v-alert
        type="error"
        variant="tonal"
        class="ma-4"
      >
        {{ error }}
        <template #append>
          <v-btn
            size="small"
            variant="text"
            @click="load"
          >
            重试
          </v-btn>
        </template>
      </v-alert>
    </div>

    <div
      v-else-if="loading && !book"
      class="reader-center"
    >
      <v-progress-circular
        indeterminate
        color="white"
      />
    </div>

    <div
      v-else-if="pageCount === 0"
      class="reader-center reader-empty"
    >
      这本书没有可阅读的页面（媒体状态：{{ book?.media?.status || '未知' }}）
    </div>

    <template v-else>
      <!-- 滚动模式：垂直条漫，原生懒加载 -->
      <div
        v-if="settings.mode === 'scroll'"
        ref="scrollEl"
        class="reader-scroll"
        @click="onScrollAreaClick"
      >
        <div
          v-for="n in pageCount"
          :key="n"
          :ref="(el) => setPageEl(n, el)"
          :data-page="n"
          class="reader-page"
        >
          <img
            v-if="!imgError[n]"
            :src="pageUrl(n)"
            class="reader-img"
            :class="`reader-img--${settings.fit}`"
            loading="lazy"
            decoding="async"
            alt=""
            @error="imgError[n] = true"
          />
          <div
            v-else
            class="reader-broken"
          >
            第 {{ n }} 页加载失败
            <v-btn
              size="small"
              variant="text"
              color="white"
              @click="retryPage(n)"
            >
              重试
            </v-btn>
          </div>
        </div>
      </div>

      <!-- 单页 / 双页 -->
      <div
        v-else
        class="reader-single"
        @wheel="onWheel"
        @touchstart="onTouchStart"
        @touchend="onTouchEnd"
        @pointerdown="onPointerDown"
        @pointermove="onPointerMove"
        @pointerup="onPointerUp"
        @pointercancel="onPointerUp"
      >
        <div
          class="reader-pages"
          :class="{ 'reader-pages--rtl': settings.mode === 'double' && settings.rtl }"
          :style="imgStyle"
        >
          <template
            v-for="n in visiblePages"
            :key="n"
          >
            <img
              v-if="!imgError[n]"
              :src="pageUrl(n)"
              class="reader-img"
              :class="`reader-img--${settings.fit}`"
              decoding="async"
              alt=""
              draggable="false"
              @error="imgError[n] = true"
            />
            <div
              v-else
              class="reader-broken"
            >
              第 {{ n }} 页加载失败
              <v-btn
                size="small"
                variant="text"
                color="white"
                @click="retryPage(n)"
              >
                重试
              </v-btn>
            </div>
          </template>
        </div>
        <!-- 点击热区：左 28% 上一页 / 右 28% 下一页 / 中间切换工具条（双页时左右按 RTL 翻转） -->
        <div
          class="reader-zone reader-zone--left"
          @click="clickPrev"
        />
        <div
          class="reader-zone reader-zone--mid"
          @click="barVisible = !barVisible"
        />
        <div
          class="reader-zone reader-zone--right"
          @click="clickNext"
        />
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiJson } from '@/functions/api'
import { ApiBaseUrl } from '@/api/base'

interface BookInfo {
  id: string
  name: string
  metadata?: { title?: string }
  media?: { pagesCount?: number; status?: string; mediaType?: string }
  readProgress?: { page?: number; completed?: boolean }
}

interface ReaderSettings {
  mode: 'scroll' | 'single' | 'double'
  fit: 'width' | 'height' | 'original'
  bg: 'black' | 'gray' | 'white'
  rtl: boolean
  coverOffset: boolean
  autoNext: boolean
}

const SETTINGS_KEY = 'komga.nextui.reader'

const route = useRoute()
const router = useRouter()
const bookId = computed(() => String(route.params.id ?? ''))
const incognito = computed(() => String(route.query.incognito ?? '') === 'true')

const book = ref<BookInfo | null>(null)
const loading = ref(false)
const error = ref('')
const currentPage = ref(1)
const sliderPage = ref(1)
const barVisible = ref(true)
const imgError = reactive<Record<number, boolean>>({})
const scrollEl = ref<HTMLElement | null>(null)
const pageEls = new Map<number, HTMLElement>()
const isFullscreen = ref(false)
const settingsOpen = ref(false)
const thumbOpen = ref(false)
const zoom = ref(1)
const pan = reactive({ x: 0, y: 0 })

const prevBook = ref<BookInfo | null>(null)
const nextBook = ref<BookInfo | null>(null)

const settings = ref<ReaderSettings>(loadSettings())

function loadSettings(): ReaderSettings {
  const def: ReaderSettings = {
    mode: 'scroll',
    fit: 'width',
    bg: 'black',
    rtl: false,
    coverOffset: false,
    autoNext: false,
  }
  try {
    const raw = localStorage.getItem(SETTINGS_KEY)
    return raw ? { ...def, ...JSON.parse(raw) } : def
  } catch {
    return def
  }
}

watch(
  settings,
  (v) => {
    try {
      localStorage.setItem(SETTINGS_KEY, JSON.stringify(v))
    } catch {
      /* 忽略存储失败 */
    }
    // 切换双页/方向时把当前页对齐到合法起始页
    if (v.mode === 'double' && !doubleStarts.value.includes(currentPage.value)) {
      currentPage.value = snapDoubleStart(currentPage.value)
    }
    zoom.value = 1
    pan.x = 0
    pan.y = 0
  },
  { deep: true },
)

const title = computed(() => book.value?.metadata?.title || book.value?.name || '阅读')
const pageCount = computed(() => book.value?.media?.pagesCount ?? 0)
const classicUrl = computed(
  () => `${ApiBaseUrl.noSlash}/classic/book/${encodeURIComponent(bookId.value)}/read?incognito=${incognito.value}`,
)

// 双页的合法起始页列表（coverOffset=true 时第 1 页单独，之后 (2,3),(4,5)…）
const doubleStarts = computed<number[]>(() => {
  const total = pageCount.value
  const arr: number[] = []
  if (!total) return arr
  if (settings.value.coverOffset) {
    arr.push(1)
    for (let i = 2; i <= total; i += 2) arr.push(i)
  } else {
    for (let i = 1; i <= total; i += 2) arr.push(i)
  }
  return arr
})

function snapDoubleStart(n: number) {
  const starts = doubleStarts.value
  if (!starts.length) return 1
  let best = starts[0]!
  for (const s of starts) if (s <= n) best = s
  return best
}

const visiblePages = computed<number[]>(() => {
  const total = pageCount.value
  if (!total || settings.value.mode === 'scroll') return []
  if (settings.value.mode === 'single') return [currentPage.value]
  const arr = [currentPage.value]
  if (settings.value.coverOffset && currentPage.value === 1) return arr
  if (currentPage.value + 1 <= total) arr.push(currentPage.value + 1)
  return arr
})

const imgStyle = computed(() => {
  if (zoom.value === 1 && pan.x === 0 && pan.y === 0) return undefined
  return { transform: `translate(${pan.x}px, ${pan.y}px) scale(${zoom.value})` }
})

watch(currentPage, (v) => {
  sliderPage.value = v
  zoom.value = 1
  pan.x = 0
  pan.y = 0
  if (settings.value.mode !== 'scroll') {
    if (imgError[v]) delete imgError[v]
    preloadNeighbors()
  }
  scheduleSave()
})

function pageUrl(n: number) {
  return `/api/v1/books/${encodeURIComponent(bookId.value)}/pages/${n}`
}

function setPageEl(n: number, el: unknown) {
  if (el instanceof HTMLElement) pageEls.set(n, el)
  else pageEls.delete(n)
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const d = await apiJson<BookInfo>(`/api/v1/books/${encodeURIComponent(bookId.value)}`)
    book.value = d
    const count = d.media?.pagesCount ?? 0
    const rp = d.readProgress
    let start = rp && !rp.completed ? Math.max(1, Math.min(rp.page ?? 1, Math.max(1, count))) : 1
    if (settings.value.mode === 'double') start = snapDoubleStart(start)
    currentPage.value = start
    sliderPage.value = start
    await nextTick()
    if (settings.value.mode === 'scroll') {
      scrollToPage(start, false)
      setupObserver()
    } else {
      preloadNeighbors()
    }
  } catch (e) {
    error.value = `加载失败：${(e as Error)?.message ?? e}`
  } finally {
    loading.value = false
  }
}

async function loadSiblings() {
  try {
    nextBook.value = await apiJson<BookInfo>(`/api/v1/books/${encodeURIComponent(bookId.value)}/next`)
  } catch {
    nextBook.value = null
  }
  try {
    prevBook.value = await apiJson<BookInfo>(`/api/v1/books/${encodeURIComponent(bookId.value)}/previous`)
  } catch {
    prevBook.value = null
  }
}

// ─── 滚动模式：IntersectionObserver 跟踪当前页 ───────────────────────────
let observer: IntersectionObserver | null = null
const ratios = new Map<number, number>()

function setupObserver() {
  observer?.disconnect()
  if (!scrollEl.value) return
  observer = new IntersectionObserver(
    (entries) => {
      for (const en of entries) {
        const n = Number((en.target as HTMLElement).dataset.page)
        if (n) ratios.set(n, en.intersectionRatio)
      }
      let best = currentPage.value
      let max = 0
      for (const [n, r] of ratios) {
        if (r > max) {
          max = r
          best = n
        }
      }
      if (max > 0 && best !== currentPage.value && Math.abs(best - currentPage.value) <= 1) {
        currentPage.value = best
      }
    },
    { root: scrollEl.value, threshold: [0, 0.25, 0.5, 0.75, 1] },
  )
  for (const [, el] of pageEls) observer.observe(el)
}

function scrollToPage(n: number, smooth = true) {
  const el = pageEls.get(n)
  if (el) el.scrollIntoView({ behavior: smooth ? 'smooth' : 'auto', block: 'start' })
}

watch(
  () => settings.value.mode,
  async (mode) => {
    await nextTick()
    if (mode === 'scroll') {
      if (!doubleStarts.value.includes(currentPage.value)) {
        currentPage.value = Math.min(pageCount.value, currentPage.value)
      }
      scrollToPage(currentPage.value, false)
      setupObserver()
    } else {
      observer?.disconnect()
      if (mode === 'double') currentPage.value = snapDoubleStart(currentPage.value)
      await nextTick()
      preloadNeighbors()
    }
  },
)

// ─── 导航 ──────────────────────────────────────────────────────────────────
function goTo(n: number) {
  let p = Math.max(1, Math.min(pageCount.value, n))
  if (settings.value.mode === 'double') p = snapDoubleStart(p)
  if (p === currentPage.value) return
  currentPage.value = p
  if (settings.value.mode === 'scroll') scrollToPage(p)
}

function onSlider() {
  goTo(sliderPage.value)
}

function jumpFromThumb(n: number) {
  goTo(n)
  thumbOpen.value = false
}

function stepNext() {
  if (settings.value.mode === 'double') {
    const starts = doubleStarts.value
    const idx = starts.indexOf(currentPage.value)
    return idx >= 0 && idx < starts.length - 1 ? starts[idx + 1]! : null
  }
  return currentPage.value < pageCount.value ? currentPage.value + 1 : null
}

function stepPrev() {
  if (settings.value.mode === 'double') {
    const starts = doubleStarts.value
    const idx = starts.indexOf(currentPage.value)
    return idx > 0 ? starts[idx - 1]! : null
  }
  return currentPage.value > 1 ? currentPage.value - 1 : null
}

function atScrollEnd() {
  const el = scrollEl.value
  if (!el) return false
  return el.scrollTop + el.clientHeight >= el.scrollHeight - 4
}

function goNext() {
  if (settings.value.mode === 'scroll') {
    if (scrollEl.value) {
      if (atScrollEnd()) {
        maybeAutoNext()
        return
      }
      scrollEl.value.scrollBy({ top: scrollEl.value.clientHeight * 0.9, behavior: 'smooth' })
    }
    return
  }
  const n = stepNext()
  if (n == null) {
    maybeAutoNext()
    return
  }
  currentPage.value = n
}

function goPrev() {
  if (settings.value.mode === 'scroll') {
    if (scrollEl.value) scrollEl.value.scrollBy({ top: -scrollEl.value.clientHeight * 0.9, behavior: 'smooth' })
    return
  }
  const n = stepPrev()
  if (n == null) return
  currentPage.value = n
}

function maybeAutoNext() {
  if (currentPage.value >= pageCount.value && settings.value.autoNext && nextBook.value) {
    goNextBook()
  }
}

function clickNext() {
  if (settings.value.mode === 'single' && settings.value.rtl) goPrev()
  else if (settings.value.mode === 'double' && settings.value.rtl) goPrev()
  else goNext()
}
function clickPrev() {
  if ((settings.value.mode === 'single' || settings.value.mode === 'double') && settings.value.rtl) goNext()
  else goPrev()
}

function preloadNeighbors() {
  for (const n of [currentPage.value - 1, currentPage.value + 1, currentPage.value + 2]) {
    if (n >= 1 && n <= pageCount.value) {
      const img = new Image()
      img.src = pageUrl(n)
    }
  }
}

function retryPage(n: number) {
  delete imgError[n]
}

function onScrollAreaClick() {
  // 滚动模式：点空白区域切换顶栏（不干扰图片点击）
  barVisible.value = !barVisible.value
}

function onBackdropClick() {
  if (settingsOpen.value) settingsOpen.value = false
  else if (thumbOpen.value) thumbOpen.value = false
}

function toggleThumbs() {
  thumbOpen.value = !thumbOpen.value
  if (thumbOpen.value) settingsOpen.value = false
}
function toggleSettings() {
  settingsOpen.value = !settingsOpen.value
  if (settingsOpen.value) thumbOpen.value = false
}

// ─── 缩放/平移（单页、双页）────────────────────────────────────────────────
function zoomIn() {
  zoom.value = Math.min(4, Math.round((zoom.value + 0.25) * 100) / 100)
}
function zoomOut() {
  zoom.value = Math.max(0.5, Math.round((zoom.value - 0.25) * 100) / 100)
  if (zoom.value <= 1) {
    zoom.value = 1
    pan.x = 0
    pan.y = 0
  }
}
function resetZoom() {
  zoom.value = 1
  pan.x = 0
  pan.y = 0
}

function onWheel(e: WheelEvent) {
  if (settings.value.mode === 'scroll') return
  if (e.ctrlKey || e.metaKey) {
    e.preventDefault()
    if (e.deltaY < 0) zoomIn()
    else zoomOut()
  }
}

let dragStart: { x: number; y: number; px: number; py: number } | null = null
function onPointerDown(e: PointerEvent) {
  if (zoom.value <= 1) return
  dragStart = { x: e.clientX, y: e.clientY, px: pan.x, py: pan.y }
  ;(e.currentTarget as HTMLElement).setPointerCapture?.(e.pointerId)
}
function onPointerMove(e: PointerEvent) {
  if (!dragStart) return
  pan.x = dragStart.px + (e.clientX - dragStart.x)
  pan.y = dragStart.py + (e.clientY - dragStart.y)
}
function onPointerUp() {
  dragStart = null
}

// 触摸滑动翻页（单页/双页，未缩放时）
let touchStart: { x: number; y: number } | null = null
function onTouchStart(e: TouchEvent) {
  if (zoom.value !== 1 || !e.touches.length) return
  touchStart = { x: e.touches[0]!.clientX, y: e.touches[0]!.clientY }
}
function onTouchEnd(e: TouchEvent) {
  if (!touchStart || zoom.value !== 1 || !e.changedTouches.length) return
  const dx = e.changedTouches[0]!.clientX - touchStart.x
  const dy = e.changedTouches[0]!.clientY - touchStart.y
  touchStart = null
  if (Math.abs(dx) < 50 || Math.abs(dx) < Math.abs(dy)) return
  const goNextSwipe = settings.value.rtl ? dx > 0 : dx < 0
  if (goNextSwipe) goNext()
  else goPrev()
}

// ─── 进度保存 ──────────────────────────────────────────────────────────────
let saveTimer: ReturnType<typeof setTimeout> | undefined
let dirty = false

function scheduleSave() {
  if (incognito.value || !book.value || pageCount.value === 0) return
  dirty = true
  clearTimeout(saveTimer)
  saveTimer = setTimeout(() => void saveProgress(), 900)
}

async function saveProgress() {
  if (!dirty || incognito.value || !book.value || pageCount.value === 0) return
  dirty = false
  const page = currentPage.value
  const body = page >= pageCount.value ? { page, completed: true } : { page }
  try {
    await apiJson(`/api/v1/books/${encodeURIComponent(bookId.value)}/read-progress`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    })
  } catch {
    /* 进度保存失败不打扰阅读 */
  }
}

// ─── 键盘 / 全屏 / 退出 / 跨本 ─────────────────────────────────────────────
function onKeydown(e: KeyboardEvent) {
  if (e.ctrlKey || e.metaKey || e.altKey) return
  if (e.key === 'Escape') {
    if (settingsOpen.value) settingsOpen.value = false
    else if (thumbOpen.value) thumbOpen.value = false
    else if (isFullscreen.value) void document.exitFullscreen()
    else exitReader()
    return
  }
  switch (e.key) {
    case 'ArrowRight':
    case 'PageDown':
    case ' ':
      e.preventDefault()
      if (e.key === ' ' && settings.value.rtl && settings.value.mode !== 'scroll') goPrev()
      else goNext()
      break
    case 'ArrowLeft':
    case 'PageUp':
      e.preventDefault()
      goPrev()
      break
    case 'Home':
      e.preventDefault()
      goTo(1)
      break
    case 'End':
      e.preventDefault()
      goTo(pageCount.value)
      break
    case '+':
    case '=':
      e.preventDefault()
      zoomIn()
      break
    case '-':
      e.preventDefault()
      zoomOut()
      break
    case '0':
      e.preventDefault()
      resetZoom()
      break
    case 'f':
      e.preventDefault()
      void toggleFullscreen()
      break
  }
}

function onFullscreenChange() {
  isFullscreen.value = !!document.fullscreenElement
}

async function toggleFullscreen() {
  try {
    if (document.fullscreenElement) await document.exitFullscreen()
    else await document.documentElement.requestFullscreen()
  } catch {
    /* 用户手势或浏览器限制 */
  }
}

function exitReader() {
  void saveProgress()
  if (window.history.length > 1) router.back()
  else void router.push(`/book/${encodeURIComponent(bookId.value)}`)
}

async function goNextBook() {
  if (!nextBook.value) return
  await saveProgress()
  void router.replace(`/reader/${encodeURIComponent(nextBook.value.id)}${incognito.value ? '?incognito=true' : ''}`)
}
async function goPrevBook() {
  if (!prevBook.value) return
  await saveProgress()
  void router.replace(`/reader/${encodeURIComponent(prevBook.value.id)}${incognito.value ? '?incognito=true' : ''}`)
}

// 同一路由切换书（跨本）时重新加载
watch(bookId, async () => {
  observer?.disconnect()
  pageEls.clear()
  for (const k of Object.keys(imgError)) delete imgError[k]
  ratios.clear()
  book.value = null
  error.value = ''
  currentPage.value = 1
  sliderPage.value = 1
  zoom.value = 1
  pan.x = 0
  pan.y = 0
  await load()
  await loadSiblings()
})

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  document.addEventListener('fullscreenchange', onFullscreenChange)
  void load()
  void loadSiblings()
})

onBeforeUnmount(() => {
  clearTimeout(saveTimer)
  void saveProgress()
  observer?.disconnect()
  window.removeEventListener('keydown', onKeydown)
  document.removeEventListener('fullscreenchange', onFullscreenChange)
})
</script>

<style scoped>
.reader {
  position: fixed;
  inset: 0;
  z-index: 2000;
  overflow: hidden;
  user-select: none;
  color: #fff;
}
.reader--bg-black {
  background: #000;
}
.reader--bg-gray {
  background: #333;
}
.reader--bg-white {
  background: #fff;
}
.reader-bar {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  gap: 2px;
  height: 52px;
  padding: 0 8px;
  background: linear-gradient(to bottom, rgba(0, 0, 0, 0.78), rgba(0, 0, 0, 0.35));
  color: #fff;
  transition: transform 0.2s ease, opacity 0.2s ease;
}
.reader-bar--hidden {
  transform: translateY(-100%);
  opacity: 0;
  pointer-events: none;
}
.reader-title {
  max-width: 32vw;
  font-size: 0.9rem;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  margin: 0 6px;
}
.reader-counter {
  font-size: 0.85rem;
  opacity: 0.85;
  white-space: nowrap;
  margin: 0 6px;
}
.reader-zoom-chip {
  cursor: pointer;
}
.reader-slider {
  position: absolute;
  top: 52px;
  left: 0;
  right: 0;
  z-index: 9;
  padding: 4px 16px 6px;
  background: rgba(0, 0, 0, 0.35);
}
.reader-slider input[type='range'] {
  width: 100%;
  accent-color: #78baec;
}
.reader-settings {
  position: absolute;
  top: 56px;
  right: 12px;
  z-index: 20;
  width: min(360px, calc(100vw - 24px));
  padding: 12px 14px;
  border-radius: 8px;
  background: rgba(20, 20, 24, 0.96);
  color: #eee;
  display: flex;
  flex-direction: column;
  gap: 8px;
  box-shadow: 0 6px 24px rgba(0, 0, 0, 0.5);
}
.rs-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.rs-label {
  font-size: 0.82rem;
  opacity: 0.9;
}
.rs-row--hint {
  font-size: 0.72rem;
  opacity: 0.65;
  display: block;
  line-height: 1.5;
}
.rs-link {
  color: #78baec;
  font-size: 0.8rem;
  text-decoration: underline;
}
.reader-thumbs {
  position: absolute;
  top: 56px;
  right: 12px;
  bottom: 12px;
  z-index: 20;
  width: min(360px, calc(100vw - 24px));
  background: rgba(20, 20, 24, 0.96);
  color: #eee;
  border-radius: 8px;
  display: flex;
  flex-direction: column;
  box-shadow: 0 6px 24px rgba(0, 0, 0, 0.5);
}
.reader-thumbs-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 12px;
  font-size: 0.85rem;
  border-bottom: 1px solid rgba(255, 255, 255, 0.12);
}
.reader-thumbs-grid {
  padding: 8px;
  overflow-y: auto;
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}
.reader-thumb {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  background: rgba(255, 255, 255, 0.06);
  border: 2px solid transparent;
  border-radius: 4px;
  padding: 4px;
  color: #ccc;
  font-size: 0.72rem;
  cursor: pointer;
}
.reader-thumb--active {
  border-color: rgb(var(--v-theme-primary));
  color: #fff;
}
.reader-thumb img {
  width: 100%;
  height: auto;
  display: block;
  border-radius: 2px;
}
.reader-hotspot {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 36px;
  z-index: 4;
}
.reader-scroll {
  position: absolute;
  inset: 0;
  overflow-y: auto;
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
}
.reader-page {
  display: flex;
  justify-content: center;
}
.reader-img {
  display: block;
  max-width: none;
}
.reader-img--width {
  width: 100%;
  height: auto;
  max-width: 100%;
}
.reader-img--height {
  max-height: 100vh;
  max-width: 100vw;
  width: auto;
  height: auto;
}
.reader-img--original {
  width: auto;
  height: auto;
}
.reader-single {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: auto;
  touch-action: pan-x pan-y;
}
.reader-pages {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 0;
  transition: transform 0.08s linear;
  transform-origin: center center;
  cursor: grab;
}
.reader-pages--rtl {
  flex-direction: row-reverse;
}
.reader-zone {
  position: absolute;
  top: 0;
  bottom: 0;
  z-index: 2;
}
.reader-zone--left {
  left: 0;
  width: 28%;
}
.reader-zone--mid {
  left: 28%;
  right: 28%;
}
.reader-zone--right {
  right: 0;
  width: 28%;
}
.reader-center {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  text-align: center;
}
.reader-empty {
  color: #ddd;
  font-size: 0.95rem;
}
.reader-broken {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 32px 16px;
  color: #ddd;
  font-size: 0.9rem;
}
</style>

<route lang="yaml">
meta:
  layout: single
</route>
