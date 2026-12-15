<template>
  <div class="reader" :class="`reader--bg-${settings.bg}`">
    <!-- 顶栏：随单页模式点击中部切换 -->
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
        :icon="settings.mode === 'scroll' ? 'i-mdi:book-open-page-variant' : 'i-mdi:view-stream'"
        variant="text"
        density="compact"
        color="white"
        :title="settings.mode === 'scroll' ? '切换为单页模式' : '切换为滚动模式'"
        @click="toggleMode"
      />
      <v-btn
        variant="text"
        density="compact"
        color="white"
        :title="`适应方式：${fitLabel}`"
        @click="cycleFit"
      >
        {{ fitLabel }}
      </v-btn>
      <v-btn
        v-if="settings.mode === 'single'"
        icon="i-mdi:format-textdirection-l-to-r"
        variant="text"
        density="compact"
        color="white"
        :title="settings.rtl ? '阅读方向：从右到左' : '阅读方向：从左到右'"
        @click="settings.rtl = !settings.rtl"
      />
      <v-btn
        icon="i-mdi:theme-light-dark"
        variant="text"
        density="compact"
        color="white"
        title="切换背景色"
        @click="cycleBg"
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

    <!-- 单页模式下显示顶栏的热区（顶栏隐藏时） -->
    <div
      v-if="!barVisible"
      class="reader-hotspot"
      @click="barVisible = true"
    />

    <div v-if="error" class="reader-center">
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

    <div v-else-if="loading && !book" class="reader-center">
      <v-progress-circular indeterminate color="white" />
    </div>

    <div v-else-if="pageCount === 0" class="reader-center reader-empty">
      这本书没有可阅读的页面（媒体状态：{{ book?.media?.status || '未知' }}）
    </div>

    <template v-else>
      <!-- 滚动模式：垂直条漫，原生懒加载 -->
      <div
        v-if="settings.mode === 'scroll'"
        ref="scrollEl"
        class="reader-scroll"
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
          <div v-else class="reader-broken">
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

      <!-- 单页模式 -->
      <div
        v-else
        class="reader-single"
      >
        <img
          v-if="!imgError[currentPage]"
          :src="pageUrl(currentPage)"
          class="reader-img"
          :class="`reader-img--${settings.fit}`"
          decoding="async"
          alt=""
          @error="imgError[currentPage] = true"
        />
        <div v-else class="reader-broken">
          第 {{ currentPage }} 页加载失败
          <v-btn
            size="small"
            variant="text"
            color="white"
            @click="retryPage(currentPage)"
          >
            重试
          </v-btn>
        </div>
        <!-- 点击热区：左 28% 上一页 / 右 28% 下一页 / 中间切换工具条 -->
        <div class="reader-zone reader-zone--left" @click="clickPrev" />
        <div class="reader-zone reader-zone--mid" @click="barVisible = !barVisible" />
        <div class="reader-zone reader-zone--right" @click="clickNext" />
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiJson } from '@/functions/api'

interface BookInfo {
  id: string
  name: string
  metadata?: { title?: string }
  media?: { pagesCount?: number; status?: string; mediaType?: string }
  readProgress?: { page?: number; completed?: boolean }
}

interface ReaderSettings {
  mode: 'scroll' | 'single'
  fit: 'width' | 'height' | 'original'
  bg: 'black' | 'white' | 'gray'
  rtl: boolean
}

const SETTINGS_KEY = 'komga.nextui.reader'

const route = useRoute()
const router = useRouter()
const bookId = String(route.params.id ?? '')
const incognito = String(route.query.incognito ?? '') === 'true'

const book = ref<BookInfo | null>(null)
const loading = ref(false)
const error = ref('')
const currentPage = ref(1)
const barVisible = ref(true)
const imgError = reactive<Record<number, boolean>>({})
const scrollEl = ref<HTMLElement | null>(null)
const pageEls = new Map<number, HTMLElement>()
const isFullscreen = ref(false)

const settings = ref<ReaderSettings>(loadSettings())

function loadSettings(): ReaderSettings {
  const def: ReaderSettings = { mode: 'scroll', fit: 'width', bg: 'black', rtl: false }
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
  },
  { deep: true },
)

const title = computed(() => book.value?.metadata?.title || book.value?.name || '阅读')
const pageCount = computed(() => book.value?.media?.pagesCount ?? 0)
const fitLabel = computed(() => ({ width: '宽', height: '高', original: '原' })[settings.value.fit])

function pageUrl(n: number) {
  return `/api/v1/books/${encodeURIComponent(bookId)}/pages/${n}`
}

function setPageEl(n: number, el: unknown) {
  if (el instanceof HTMLElement) pageEls.set(n, el)
  else pageEls.delete(n)
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const d = await apiJson<BookInfo>(`/api/v1/books/${encodeURIComponent(bookId)}`)
    book.value = d
    const count = d.media?.pagesCount ?? 0
    const rp = d.readProgress
    const start =
      rp && !rp.completed ? Math.max(1, Math.min(rp.page ?? 1, Math.max(1, count))) : 1
    currentPage.value = start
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
      if (max > 0 && best !== currentPage.value) currentPage.value = best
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
      scrollToPage(currentPage.value, false)
      setupObserver()
    } else observer?.disconnect()
  },
)

// ─── 导航 ──────────────────────────────────────────────────────────────────
function goTo(n: number) {
  const p = Math.max(1, Math.min(pageCount.value, n))
  if (p === currentPage.value) return
  currentPage.value = p
  if (settings.value.mode === 'single') preloadNeighbors()
  else scrollToPage(p)
}

function goNext() {
  if (settings.value.mode === 'scroll') {
    if (scrollEl.value) scrollEl.value.scrollBy({ top: scrollEl.value.clientHeight * 0.9, behavior: 'smooth' })
    if (currentPage.value >= pageCount.value && scrollEl.value) {
      scrollEl.value.scrollTo({ top: scrollEl.value.scrollHeight, behavior: 'smooth' })
    }
    return
  }
  if (currentPage.value >= pageCount.value) return
  currentPage.value += 1
  preloadNeighbors()
}

function goPrev() {
  if (settings.value.mode === 'scroll') {
    if (scrollEl.value) scrollEl.value.scrollBy({ top: -scrollEl.value.clientHeight * 0.9, behavior: 'smooth' })
    return
  }
  if (currentPage.value <= 1) return
  currentPage.value -= 1
  preloadNeighbors()
}

function clickNext() {
  if (settings.value.rtl) goPrev()
  else goNext()
}
function clickPrev() {
  if (settings.value.rtl) goNext()
  else goPrev()
}

function preloadNeighbors() {
  for (const n of [currentPage.value - 1, currentPage.value + 1]) {
    if (n >= 1 && n <= pageCount.value) {
      const img = new Image()
      img.src = pageUrl(n)
    }
  }
}

watch(currentPage, () => {
  if (settings.value.mode === 'single' && imgError[currentPage.value]) delete imgError[currentPage.value]
  scheduleSave()
})

// 切换单页页号时清除破图标记以便重试
function retryPage(n: number) {
  delete imgError[n]
}

// ─── 进度保存 ──────────────────────────────────────────────────────────────
let saveTimer: ReturnType<typeof setTimeout> | undefined
let dirty = false

function scheduleSave() {
  if (incognito || !book.value || pageCount.value === 0) return
  dirty = true
  clearTimeout(saveTimer)
  saveTimer = setTimeout(() => void saveProgress(), 900)
}

async function saveProgress() {
  if (!dirty || incognito || !book.value || pageCount.value === 0) return
  dirty = false
  const page = currentPage.value
  const body = page >= pageCount.value ? { page, completed: true } : { page }
  try {
    await apiJson(`/api/v1/books/${encodeURIComponent(bookId)}/read-progress`, {
      method: 'PATCH',
      body: JSON.stringify(body),
    })
  } catch {
    /* 进度保存失败不打扰阅读 */
  }
}

// ─── 键盘 / 全屏 / 退出 ────────────────────────────────────────────────────
function onKeydown(e: KeyboardEvent) {
  if (e.ctrlKey || e.metaKey || e.altKey) return
  switch (e.key) {
    case 'Escape':
      if (isFullscreen.value) void document.exitFullscreen()
      else exitReader()
      break
    case 'ArrowRight':
    case 'PageDown':
    case ' ':
      e.preventDefault()
      if (e.key === ' ' && settings.value.rtl && settings.value.mode === 'single') goPrev()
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
  else void router.push(`/book/${encodeURIComponent(bookId)}`)
}

function toggleMode() {
  settings.value.mode = settings.value.mode === 'scroll' ? 'single' : 'scroll'
}
function cycleFit() {
  const order: ReaderSettings['fit'][] = ['width', 'height', 'original']
  settings.value.fit = order[(order.indexOf(settings.value.fit) + 1) % order.length]!
}
function cycleBg() {
  const order: ReaderSettings['bg'][] = ['black', 'gray', 'white']
  settings.value.bg = order[(order.indexOf(settings.value.bg) + 1) % order.length]!
  barVisible.value = true
}

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  document.addEventListener('fullscreenchange', onFullscreenChange)
  void load()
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
  z-index: 5;
  display: flex;
  align-items: center;
  gap: 8px;
  height: 52px;
  padding: 0 10px;
  background: linear-gradient(to bottom, rgba(0, 0, 0, 0.78), rgba(0, 0, 0, 0.35));
  color: #fff;
  transition: transform 0.2s ease, opacity 0.2s ease;
}
.reader-bar--hidden {
  transform: translateY(-100%);
  opacity: 0;
  pointer-events: none;
}
.reader-hotspot {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 36px;
  z-index: 4;
}
.reader-title {
  max-width: 45vw;
  font-size: 0.9rem;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.reader-counter {
  font-size: 0.85rem;
  opacity: 0.85;
  white-space: nowrap;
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
