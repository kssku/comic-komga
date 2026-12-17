<template>
  <EpubReader
    v-if="isEpub"
    :book-id="bookId"
    :title="title"
    :incognito="incognito"
    @exit="exitReader"
  />
  <div v-else class="reader" :class="`reader--bg-${settings.bg}`" @click.self="onBackdropClick">
    <header class="rb" :class="{ 'rb--hidden': !barVisible }">
      <div class="rb-side">
        <button type="button" class="rbtn" aria-label="退出阅读" title="退出 (Esc)" @click="exitReader">
          <v-icon icon="i-mdi:arrow-left" size="22" />
        </button>
        <div class="rb-title" :title="title">{{ title }}</div>
      </div>
      <div class="rb-side">
        <div class="rb-counter" aria-live="polite">{{ currentPage }}<span> / {{ pageCount }}</span></div>
        <button v-if="prevBook" type="button" class="rbtn" title="上一本" @click="goPrevBook">
          <v-icon icon="i-mdi:skip-previous" size="20" />
        </button>
        <button v-if="nextBook" type="button" class="rbtn" title="下一本" @click="goNextBook">
          <v-icon icon="i-mdi:skip-next" size="20" />
        </button>
        <div v-if="settings.mode !== 'scroll'" class="rgroup">
          <button type="button" class="rbtn rbtn--sm" title="缩小 (-)" @click="zoomOut">
            <v-icon icon="i-mdi:minus" size="18" />
          </button>
          <button type="button" class="rpct" title="复位缩放 (0)" @click="resetZoom">{{ Math.round(zoom * 100) }}%</button>
          <button type="button" class="rbtn rbtn--sm" title="放大 (+)" @click="zoomIn">
            <v-icon icon="i-mdi:plus" size="18" />
          </button>
        </div>
        <div class="rgroup">
          <button type="button" class="rbtn rbtn--sm" :class="{ 'rbtn--on': thumbOpen }" title="页面缩略图" @click="toggleThumbs">
            <v-icon icon="i-mdi:view-carousel-outline" size="20" />
          </button>
          <button type="button" class="rbtn rbtn--sm" :class="{ 'rbtn--on': settingsOpen }" title="阅读设置" @click="toggleSettings">
            <v-icon icon="i-mdi:tune-variant" size="20" />
          </button>
        </div>
        <button type="button" class="rbtn" :title="isFullscreen ? '退出全屏 (f)' : '全屏 (f)'" @click="toggleFullscreen">
          <v-icon :icon="isFullscreen ? 'i-mdi:fullscreen-exit' : 'i-mdi:fullscreen'" size="20" />
        </button>
      </div>
    </header>

    <section v-if="settingsOpen" class="rpanel rpanel--settings" role="dialog" aria-label="阅读设置" @click.stop>
      <header class="rpanel-head">
        <span class="rpanel-title">阅读设置</span>
        <button type="button" class="rbtn rbtn--sm" title="关闭" @click="settingsOpen = false">
          <v-icon icon="i-mdi:close" size="18" />
        </button>
      </header>
      <div class="rs">
        <div class="rs-label">阅读模式</div>
        <v-btn-toggle v-model="settings.mode" mandatory divided density="compact" variant="tonal" color="primary" class="rs-seg">
          <v-btn value="scroll" class="rs-seg-btn">滚动</v-btn>
          <v-btn value="single" class="rs-seg-btn">单页</v-btn>
          <v-btn value="double" class="rs-seg-btn">双页</v-btn>
        </v-btn-toggle>
      </div>
      <div class="rs">
        <div class="rs-label">页面适配</div>
        <v-btn-toggle v-model="settings.fit" mandatory divided density="compact" variant="tonal" color="primary" class="rs-seg">
          <v-btn value="width" class="rs-seg-btn">适应宽度</v-btn>
          <v-btn value="height" class="rs-seg-btn">适应高度</v-btn>
          <v-btn value="original" class="rs-seg-btn">原始大小</v-btn>
        </v-btn-toggle>
      </div>
      <div class="rs">
        <div class="rs-label">背景</div>
        <v-btn-toggle v-model="settings.bg" mandatory divided density="compact" variant="tonal" color="primary" class="rs-seg">
          <v-btn value="black" class="rs-seg-btn">黑</v-btn>
          <v-btn value="gray" class="rs-seg-btn">灰</v-btn>
          <v-btn value="white" class="rs-seg-btn">白</v-btn>
        </v-btn-toggle>
      </div>
      <div class="rs-divider" />
      <label class="rs-switch">
        <span>从右到左阅读（单页 / 双页）</span>
        <v-switch v-model="settings.rtl" color="primary" density="compact" hide-details inset />
      </label>
      <label class="rs-switch">
        <span>双页：封面单独显示</span>
        <v-switch v-model="settings.coverOffset" color="primary" density="compact" hide-details inset />
      </label>
      <label class="rs-switch">
        <span>读完自动下一本</span>
        <v-switch v-model="settings.autoNext" color="primary" density="compact" hide-details inset />
      </label>
      <div class="rs-divider" />
      <div class="rs-keys">
        <kbd>←</kbd> <kbd>→</kbd> 翻页 · <kbd>空格</kbd> 下一页 · <kbd>+</kbd> <kbd>-</kbd> <kbd>0</kbd> 缩放 · <kbd>Esc</kbd> 退出
      </div>
      <a :href="classicUrl" target="_blank" rel="noopener" class="rs-link">
        <v-icon icon="i-mdi:open-in-new" size="14" />
        用经典阅读器打开
      </a>
    </section>

    <aside v-if="thumbOpen" class="rpanel rpanel--thumbs" @click.stop>
      <header class="rpanel-head">
        <span class="rpanel-title">页面缩略图</span>
        <button type="button" class="rbtn rbtn--sm" title="关闭" @click="thumbOpen = false">
          <v-icon icon="i-mdi:close" size="18" />
        </button>
      </header>
      <div class="rthumbs">
        <button v-for="n in pageCount" :key="n" type="button" class="rthumb" :class="{ 'rthumb--on': n === currentPage }" @click="jumpFromThumb(n)">
          <img :src="`${pageUrl(n)}/thumbnail`" loading="lazy" alt="" />
          <span class="rthumb-num">{{ n }}</span>
        </button>
      </div>
    </aside>

    <div v-if="!barVisible" class="rhotspot" @click="barVisible = true" />

    <div v-if="notice" class="rnotice" role="status">{{ notice }}</div>
    <button
      v-if="remotePage && remotePage !== currentPage"
      type="button"
      class="rnotice rnotice--btn"
      @click="jumpToRemote"
    >
      另一窗口读到第 {{ remotePage }} 页 · 点此跳转
    </button>

    <div v-if="error" class="rcenter">
      <div class="rmsg">
        <v-icon icon="i-mdi:alert-circle-outline" size="28" />
        <div>{{ error }}</div>
        <div class="rmsg-actions">
          <button type="button" class="rbtn-ghost" @click="load">重试</button>
          <button type="button" class="rbtn-ghost" @click="goBookDetail">返回书籍详情</button>
        </div>
      </div>
    </div>
    <div v-else-if="loading && !book" class="rcenter">
      <v-progress-circular indeterminate color="white" size="32" />
    </div>
    <div v-else-if="pageCount === 0" class="rcenter">
      <div class="rmsg">
        <v-icon icon="i-mdi:book-open-page-variant-outline" size="28" />
        <div>这本书没有可阅读的页面</div>
        <div class="rmsg-sub">媒体状态：{{ book?.media?.status || '未知' }} · 类型：{{ book?.media?.mediaType || '未知' }}</div>
        <div v-if="book?.media?.status === 'ERROR'" class="rmsg-sub">
          文件可能损坏或分析失败：可到书籍详情页重新分析，或查看服务器日志
        </div>
        <div v-else-if="book?.media?.status === 'UNKNOWN'" class="rmsg-sub">
          这本书还没分析出页面列表，且页面接口没有返回内容
        </div>
        <div class="rmsg-actions">
          <button type="button" class="rbtn-ghost" @click="load">重试</button>
          <button type="button" class="rbtn-ghost" @click="goBookDetail">返回书籍详情</button>
        </div>
      </div>
    </div>

    <template v-else>
      <div v-if="settings.mode === 'scroll'" ref="scrollEl" class="rscroll" @click="onScrollAreaClick" @scroll.passive="onScroll">
        <template v-for="(chapter, ci) in chapters" :key="chapter.book.id">
          <div v-if="ci > 0" class="rchapter-head">
            <span class="rchapter-num">第 {{ ci + 1 }} 章</span>
            <span class="rchapter-title">{{ chapterTitle(chapter) }}</span>
          </div>
          <div
            v-for="n in chapter.pagesCount"
            :key="`${chapter.book.id}:${n}`"
            :ref="(el) => setPageEl(chapter.book.id, n, el)"
            :data-page="n"
            :data-page-key="feedKey(chapter.book.id, n)"
            class="rpage"
          >
            <img
              v-if="!feedImgError[feedKey(chapter.book.id, n)]"
              :src="pageUrlFor(chapter.book.id, n)"
              class="rimg"
              :class="`rimg--${settings.fit}`"
              loading="lazy"
              decoding="async"
              alt=""
              @error="feedImgError[feedKey(chapter.book.id, n)] = true"
            />
            <div v-else class="rbroken">
              第 {{ n }} 页加载失败
              <button type="button" class="rbtn-ghost" @click="retryFeedPage(chapter.book.id, n)">重试</button>
            </div>
          </div>
        </template>

        <div class="rfeed-foot">
          <template v-if="loadingNext">
            <v-progress-circular indeterminate size="24" color="white" />
            <span>正在加载下一章…</span>
          </template>
          <template v-else-if="nextError">
            <span class="rfeed-error">{{ nextError }}</span>
            <button type="button" class="rbtn-ghost" @click="loadNextChapter">重试</button>
          </template>
          <template v-else-if="nextBook">
            <span class="rfeed-hint">下滑自动加载下一章</span>
          </template>
          <div v-else-if="siblingsLoaded" class="rend-card" role="status">
            <div class="rend-title">已经看完，是否退出？</div>
            <div class="rend-sub">已读到最后一章 · {{ title }}</div>
            <div class="rend-actions">
              <button type="button" class="rbtn-ghost rbtn-ghost--primary" @click.stop="exitReader">退出阅读</button>
              <button type="button" class="rbtn-ghost" @click.stop="goBookDetail">返回书籍详情</button>
              <button type="button" class="rbtn-ghost" @click.stop="scrollToTop">回到顶部</button>
            </div>
          </div>
          <template v-else>
            <v-progress-circular indeterminate size="24" color="white" />
          </template>
        </div>
      </div>
      <div v-else class="rsingle" :class="{ 'rsingle--zoomed': zoom > 1 }" @wheel="onWheel" @touchstart="onTouchStart" @touchend="onTouchEnd" @pointerdown="onPointerDown" @pointermove="onPointerMove" @pointerup="onPointerUp" @pointercancel="onPointerUp">
        <div class="rpages" :class="{ 'rpages--rtl': settings.mode === 'double' && settings.rtl }" :style="imgStyle">
          <template v-for="n in visiblePages" :key="n">
            <img v-if="!imgError[n]" :src="pageUrl(n)" class="rimg" :class="`rimg--${settings.fit}`" decoding="async" alt="" draggable="false" @error="imgError[n] = true" />
            <div v-else class="rbroken">
              第 {{ n }} 页加载失败
              <button type="button" class="rbtn-ghost" @click="retryPage(n)">重试</button>
            </div>
          </template>
        </div>
        <div class="rzone rzone--left" @click="clickPrev" />
        <div class="rzone rzone--mid" @click="barVisible = !barVisible" />
        <div class="rzone rzone--right" @click="clickNext" />
      </div>
    </template>

    <div v-if="endPromptOpen && settings.mode !== 'scroll'" class="rend-overlay" @click.self="endPromptOpen = false">
      <div class="rend-card" role="dialog" aria-modal="true" aria-label="阅读结束">
        <div class="rend-title">已经看完，是否退出？</div>
        <div class="rend-sub">已读到最后一页 · {{ title }}</div>
        <div class="rend-actions">
          <button type="button" class="rbtn-ghost rbtn-ghost--primary" @click.stop="exitReader">退出阅读</button>
          <button type="button" class="rbtn-ghost" @click.stop="goBookDetail">返回书籍详情</button>
          <button type="button" class="rbtn-ghost" @click.stop="endPromptOpen = false">继续停留</button>
        </div>
      </div>
    </div>

    <div v-if="pageCount > 1" ref="progressEl" class="rprogress" :class="{ 'rprogress--on': seeking }" @pointerdown="onProgressDown" @pointermove="onProgressMove" @pointerup="onProgressUp" @pointercancel="onProgressUp">
      <div class="rprogress-track">
        <div class="rprogress-fill" :style="{ width: progressPct + '%' }" />
      </div>
      <div v-if="seeking" class="rprogress-bubble" :style="{ left: seekPct + '%' }">{{ seekPage }}</div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiJson } from '@/functions/api'
import { ApiBaseUrl } from '@/api/base'
import EpubReader from '@/components/reader/EpubReader.vue'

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

interface FeedChapter {
  book: BookInfo
  pagesCount: number
}

const SETTINGS_KEY = 'komga.nextui.reader'

const route = useRoute()
const router = useRouter()
const bookId = computed(() => String(route.params.id ?? ''))
const incognito = computed(() => String(route.query.incognito ?? '') === 'true')
const readListId = computed(() => String(route.query.readListId ?? '') || null)

const book = ref<BookInfo | null>(null)
const loading = ref(false)
const error = ref('')
const currentPage = ref(1)
const barVisible = ref(true)
const imgError = reactive<Record<number, boolean>>({})
const feedImgError = reactive<Record<string, boolean>>({})
const chapters = ref<FeedChapter[]>([])
const activeChapterId = ref('')
const loadingNext = ref(false)
const nextError = ref('')
const siblingsLoaded = ref(false)
const endPromptOpen = ref(false)
const completedChapters = new Set<string>()
const scrollEl = ref<HTMLElement | null>(null)
const pageEls = new Map<string, HTMLElement>()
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

const currentChapter = computed(
  () => chapters.value.find((chapter) => chapter.book.id === activeChapterId.value) ?? chapters.value[0],
)
const progressBookId = computed(() =>
  settings.value.mode === 'scroll' ? activeChapterId.value || bookId.value : bookId.value,
)
const title = computed(() => {
  if (settings.value.mode === 'scroll') {
    const b = currentChapter.value?.book ?? book.value
    return b?.metadata?.title || b?.name || '阅读'
  }
  return book.value?.metadata?.title || book.value?.name || '阅读'
})
const isEpub = computed(() => (book.value?.media?.mediaType ?? '').toLowerCase().includes('epub'))
const pageCount = computed(() => {
  if (settings.value.mode === 'scroll') return currentChapter.value?.pagesCount ?? 0
  return book.value?.media?.pagesCount ?? 0
})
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

watch(
  () => settings.value.mode,
  async (mode, prev) => {
    if (mode !== 'scroll' && prev === 'scroll' && activeChapterId.value && activeChapterId.value !== bookId.value) {
      const targetId = activeChapterId.value
      const page = currentPage.value
      const chapter = chapters.value.find((item) => item.book.id === targetId)
      if (!incognito.value && chapter?.pagesCount) {
        const body = page >= chapter.pagesCount ? { page, completed: true } : { page }
        await apiJson(`/api/v1/books/${encodeURIComponent(targetId)}/read-progress`, {
          method: 'PATCH',
          body: JSON.stringify(body),
          keepalive: true,
        }).catch(() => undefined)
      }
      void router.replace(`/reader/${encodeURIComponent(targetId)}${readerQuery()}`)
      return
    }
    await nextTick()
    if (mode === 'scroll') {
      setupObserver()
      scrollToPage(currentPage.value, false)
    } else {
      observer?.disconnect()
      ratios.clear()
      endPromptOpen.value = false
    }
  },
)

watch(currentPage, (v) => {
  zoom.value = 1
  pan.x = 0
  pan.y = 0
  if (settings.value.mode !== 'scroll') {
    if (imgError[v]) delete imgError[v]
    preloadNeighbors()
  }
  scheduleSave()
})

function feedKey(chapterId: string, n: number) {
  return `${chapterId}:${n}`
}

function pageUrlFor(chapterId: string, n: number) {
  return `/api/v1/books/${encodeURIComponent(chapterId)}/pages/${n}`
}

function pageUrl(n: number) {
  return pageUrlFor(bookId.value, n)
}

function chapterTitle(chapter: FeedChapter) {
  return chapter.book.metadata?.title || chapter.book.name || '未命名章节'
}

function setPageEl(chapterId: string, n: number, el: unknown) {
  const key = feedKey(chapterId, n)
  if (el instanceof HTMLElement) pageEls.set(key, el)
  else pageEls.delete(key)
}

function retryFeedPage(chapterId: string, n: number) {
  delete feedImgError[feedKey(chapterId, n)]
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const d = await apiJson<BookInfo>(`/api/v1/books/${encodeURIComponent(bookId.value)}`)
    if ((d.media?.mediaType ?? '').toLowerCase().includes('epub')) {
      book.value = d
      return
    }
    let count = d.media?.pagesCount ?? 0
    if (count === 0) {
      // 未分析的书（mediaStatus=UNKNOWN）pagesCount=0，但 /pages 仍能列出页面：
      // 兜底按页面列表计数，并把分析任务丢给后端（无权限时静默忽略）
      try {
        const pages = await apiJson<Array<{ number?: number }>>(
          `/api/v1/books/${encodeURIComponent(bookId.value)}/pages`,
        )
        if (Array.isArray(pages) && pages.length > 0) {
          count = pages.length
          d.media = { ...(d.media ?? {}), pagesCount: count }
        }
      } catch {
        /* 页面列表也拿不到 → 走空页提示 */
      }
      if (d.media?.status === 'UNKNOWN') {
        // 同一本书每个会话只触发一次 analyze，避免并发分析同一个 Media 触发 jOOQ
        // "Found ProxyExtension while trying to update Media" 的 ERROR 噪声
        const guardKey = `komga.reader.analyzed.${bookId.value}`
        if (!sessionStorage.getItem(guardKey)) {
          sessionStorage.setItem(guardKey, '1')
          void apiJson(`/api/v1/books/${encodeURIComponent(bookId.value)}/analyze`, {
            method: 'POST',
          }).catch((err) => {
            const m = String((err as Error)?.message ?? err)
            if (m.includes('403') || m.includes('401')) {
              setNotice('未能自动分析此书（权限不足），按现有页数阅读')
            }
          })
        }
      }
    }
    book.value = d
    chapters.value = [{ book: d, pagesCount: count }]
    activeChapterId.value = d.id
    nextError.value = ''
    loadingNext.value = false
    const rp = d.readProgress
    let start = rp && !rp.completed ? Math.max(1, Math.min(rp.page ?? 1, Math.max(1, count))) : 1
    if (settings.value.mode === 'double') start = snapDoubleStart(start)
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

async function fetchSibling(id: string, dir: 'next' | 'previous'): Promise<BookInfo | null> {
  const bid = encodeURIComponent(id)
  // 在阅读列表里打开时按阅读列表顺序翻本，否则按同系列顺序
  const url = readListId.value
    ? `/api/v1/readlists/${encodeURIComponent(readListId.value)}/books/${bid}/${dir}`
    : `/api/v1/books/${bid}/${dir}`
  try {
    return await apiJson<BookInfo>(url)
  } catch {
    return null
  }
}

async function loadSiblings() {
  siblingsLoaded.value = false
  try {
    const [next, prev] = await Promise.all([
      fetchSibling(bookId.value, 'next'),
      fetchSibling(bookId.value, 'previous'),
    ])
    nextBook.value = next
    prevBook.value = prev
  } finally {
    siblingsLoaded.value = true
  }
}

async function loadNextChapter() {
  if (loadingNext.value || !nextBook.value || settings.value.mode !== 'scroll') return
  const candidate = nextBook.value
  loadingNext.value = true
  nextError.value = ''
  try {
    let info = candidate
    if (!info.media?.pagesCount) {
      info = await apiJson<BookInfo>(`/api/v1/books/${encodeURIComponent(info.id)}`)
    }
    let count = info.media?.pagesCount ?? 0
    if (count === 0) {
      try {
        const pages = await apiJson<Array<{ number?: number }>>(
          `/api/v1/books/${encodeURIComponent(info.id)}/pages`,
        )
        if (Array.isArray(pages) && pages.length > 0) {
          count = pages.length
          info.media = { ...(info.media ?? {}), pagesCount: count }
        }
      } catch {
        /* 页面列表不可用 → 下方提示 */
      }
    }
    if (count <= 0) {
      nextError.value = '下一章没有可阅读的页面'
      return
    }
    if (!chapters.value.some((chapter) => chapter.book.id === info.id)) {
      chapters.value.push({ book: info, pagesCount: count })
    }
    await nextTick()
    if (observer) {
      const prefix = `${info.id}:`
      for (const [key, el] of pageEls) {
        if (key.startsWith(prefix)) observer.observe(el)
      }
    }
    nextBook.value = await fetchSibling(info.id, 'next')
  } catch {
    nextError.value = '下一章加载失败，点击重试'
  } finally {
    loadingNext.value = false
  }
}

// ─── 滚动模式：IntersectionObserver 跟踪当前页 ───────────────────────────
let observer: IntersectionObserver | null = null
const ratios = new Map<string, number>()

function scheduleCompleteChapter(id: string) {
  if (incognito.value || completedChapters.has(id)) return
  const chapter = chapters.value.find((item) => item.book.id === id)
  if (!chapter?.pagesCount) return
  completedChapters.add(id)
  void apiJson(`/api/v1/books/${encodeURIComponent(id)}/read-progress`, {
    method: 'PATCH',
    body: JSON.stringify({ page: chapter.pagesCount, completed: true }),
    keepalive: true,
  }).catch(() => completedChapters.delete(id))
}

function setupObserver() {
  observer?.disconnect()
  ratios.clear()
  if (!scrollEl.value) return
  observer = new IntersectionObserver(
    (entries) => {
      for (const en of entries) {
        const key = (en.target as HTMLElement).dataset.pageKey
        if (!key) continue
        if (en.intersectionRatio > 0) ratios.set(key, en.intersectionRatio)
        else ratios.delete(key)
      }
      let bestKey = ''
      let max = 0
      for (const [key, r] of ratios) {
        if (r > max) {
          max = r
          bestKey = key
        }
      }
      if (max <= 0 || !bestKey) return
      const sep = bestKey.indexOf(':')
      const chapterId = bestKey.slice(0, sep)
      const page = Number(bestKey.slice(sep + 1))
      if (!chapterId || !page) return
      if (chapterId !== activeChapterId.value) {
        const prev = activeChapterId.value
        activeChapterId.value = chapterId
        currentPage.value = page
        endPromptOpen.value = false
        if (prev && prev !== chapterId) scheduleCompleteChapter(prev)
        scheduleSave()
      } else if (page !== currentPage.value) {
        currentPage.value = page
      }
    },
    { root: scrollEl.value, threshold: [0, 0.25, 0.5, 0.75, 1] },
  )
  for (const [, el] of pageEls) observer.observe(el)
}

function scrollToPage(n: number, smooth = true, chapterId = activeChapterId.value) {
  const el = pageEls.get(feedKey(chapterId || bookId.value, n))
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

// ─── 底部进度条：点击/拖动跳页 ───────────────────────────────────────────────
const progressEl = ref<HTMLElement | null>(null)
const seeking = ref(false)
const seekPage = ref(1)

const progressPct = computed(() => {
  if (pageCount.value <= 1) return 0
  return ((currentPage.value - 1) / (pageCount.value - 1)) * 100
})
const seekPct = computed(() => {
  if (pageCount.value <= 1) return 0
  return ((seekPage.value - 1) / (pageCount.value - 1)) * 100
})

function updateSeek(e: PointerEvent) {
  const el = progressEl.value
  if (!el) return
  const rect = el.getBoundingClientRect()
  const ratio = Math.min(1, Math.max(0, (e.clientX - rect.left) / rect.width))
  seekPage.value = Math.round(1 + ratio * (Math.max(1, pageCount.value - 1)))
}

function onProgressDown(e: PointerEvent) {
  if (pageCount.value <= 1) return
  seeking.value = true
  seekPage.value = currentPage.value
  updateSeek(e)
  ;(e.currentTarget as HTMLElement).setPointerCapture?.(e.pointerId)
}
function onProgressMove(e: PointerEvent) {
  if (seeking.value) updateSeek(e)
}
function onProgressUp(e: PointerEvent) {
  if (!seeking.value) return
  updateSeek(e)
  seeking.value = false
  goTo(seekPage.value)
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

function onScroll() {
  if (settings.value.mode !== 'scroll' || !scrollEl.value) return
  const el = scrollEl.value
  // 接近尾部时预加载下一章（留 900px 缓冲），出错后不自动连环重试
  if (el.scrollTop + el.clientHeight >= el.scrollHeight - 900 && nextBook.value && !loadingNext.value && !nextError.value) {
    void loadNextChapter()
  }
}

function scrollToTop() {
  scrollEl.value?.scrollTo({ top: 0, behavior: 'smooth' })
}

function goNext() {
  if (settings.value.mode === 'scroll') {
    if (scrollEl.value) {
      if (atScrollEnd()) {
        if (nextBook.value) {
          void loadNextChapter()
          return
        }
        if (siblingsLoaded.value && !loadingNext.value) endPromptOpen.value = true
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
  if (stepNext() === null) {
    if (nextBook.value && settings.value.autoNext) {
      goNextBook()
      return
    }
    if (!nextBook.value && siblingsLoaded.value) {
      endPromptOpen.value = true
    }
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
let retryTimer: ReturnType<typeof setTimeout> | undefined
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
  const targetBookId = progressBookId.value
  const body = page >= pageCount.value ? { page, completed: true } : { page }
  try {
    await apiJson(`/api/v1/books/${encodeURIComponent(targetBookId)}/read-progress`, {
      method: 'PATCH',
      body: JSON.stringify(body),
      keepalive: true,
    })
    broadcastProgress(targetBookId, page)
  } catch {
    // 断网/服务端异常：保留 dirty，5s 后重试（联网时也会立刻再试）
    dirty = true
    clearTimeout(retryTimer)
    retryTimer = setTimeout(() => void saveProgress(), 5000)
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
  // 设置 / 缩略图面板打开时，只保留 Esc，其余按键交给面板自身
  if (settingsOpen.value || thumbOpen.value) return
  switch (e.key) {
    case 'ArrowRight':
    case 'PageDown':
      e.preventDefault()
      if (settings.value.rtl && settings.value.mode !== 'scroll') goPrev()
      else goNext()
      break
    case 'ArrowLeft':
    case 'PageUp':
      e.preventDefault()
      if (settings.value.rtl && settings.value.mode !== 'scroll') goNext()
      else goPrev()
      break
    case ' ':
      e.preventDefault()
      goNext()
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

// ─── 多标签页进度同步（同一浏览器内提示，不互相覆盖）──────────────────────────
let channel: BroadcastChannel | null = null
let remoteTimer: ReturnType<typeof setTimeout> | undefined
const remotePage = ref<number | null>(null)

function broadcastProgress(book: string, page: number) {
  try {
    channel?.postMessage({ type: 'progress', bookId: book, page })
  } catch {
    /* 忽略 */
  }
}

function setupChannel() {
  if (typeof BroadcastChannel === 'undefined') return
  channel = new BroadcastChannel('komga-reader')
  channel.onmessage = (ev) => {
    const msg = ev.data as { type?: string; bookId?: string; page?: number }
    if (msg?.type !== 'progress' || msg.bookId !== progressBookId.value) return
    const p = Number(msg.page)
    if (!Number.isFinite(p) || p < 1 || p === currentPage.value) return
    remotePage.value = p
    clearTimeout(remoteTimer)
    remoteTimer = setTimeout(() => (remotePage.value = null), 10000)
  }
}

function jumpToRemote() {
  if (remotePage.value != null) goTo(remotePage.value)
  remotePage.value = null
}

function onOnline() {
  if (dirty) void saveProgress()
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
  else void router.push(`/book/${encodeURIComponent(progressBookId.value)}`)
}

function readerQuery(): string {
  const p = new URLSearchParams()
  if (incognito.value) p.set('incognito', 'true')
  if (readListId.value) p.set('readListId', readListId.value)
  const q = p.toString()
  return q ? `?${q}` : ''
}

async function goNextBook() {
  if (!nextBook.value) return
  if (settings.value.mode === 'scroll') {
    await loadNextChapter()
    return
  }
  await saveProgress()
  void router.replace(`/reader/${encodeURIComponent(nextBook.value.id)}${readerQuery()}`)
}
async function goPrevBook() {
  if (!prevBook.value) return
  await saveProgress()
  void router.replace(`/reader/${encodeURIComponent(prevBook.value.id)}${readerQuery()}`)
}

function goBookDetail() {
  void saveProgress()
  void router.push(`/book/${encodeURIComponent(progressBookId.value)}`)
}

// 轻提示（顶栏中间，自动消失）
const notice = ref('')
let noticeTimer: ReturnType<typeof setTimeout> | undefined
function setNotice(text: string, ms = 4500) {
  notice.value = text
  clearTimeout(noticeTimer)
  noticeTimer = setTimeout(() => (notice.value = ''), ms)
}

// 同一路由切换书（跨本）时重新加载
watch(bookId, async () => {
  observer?.disconnect()
  pageEls.clear()
  for (const k of Object.keys(imgError)) delete imgError[k]
  for (const k of Object.keys(feedImgError)) delete feedImgError[k]
  ratios.clear()
  chapters.value = []
  activeChapterId.value = ''
  loadingNext.value = false
  nextError.value = ''
  siblingsLoaded.value = false
  endPromptOpen.value = false
  completedChapters.clear()
  book.value = null
  error.value = ''
  currentPage.value = 1
  zoom.value = 1
  pan.x = 0
  pan.y = 0
  await load()
  await loadSiblings()
})

function flushOnHide() {
  if (document.visibilityState === 'hidden') void saveProgress()
}
function flushOnPageHide() {
  void saveProgress()
}

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  window.addEventListener('pagehide', flushOnPageHide)
  window.addEventListener('online', onOnline)
  document.addEventListener('visibilitychange', flushOnHide)
  setupChannel()
  document.addEventListener('fullscreenchange', onFullscreenChange)
  void (async () => {
    await load()
    await loadSiblings()
  })()
})

onBeforeUnmount(() => {
  clearTimeout(saveTimer)
  clearTimeout(noticeTimer)
  void saveProgress()
  observer?.disconnect()
  window.removeEventListener('keydown', onKeydown)
  window.removeEventListener('pagehide', flushOnPageHide)
  window.removeEventListener('online', onOnline)
  document.removeEventListener('visibilitychange', flushOnHide)
  clearTimeout(retryTimer)
  clearTimeout(remoteTimer)
  channel?.close()
  document.removeEventListener('fullscreenchange', onFullscreenChange)
})
</script>

<style scoped>
.reader {
  --rb-fg: rgba(255, 255, 255, 0.92);
  --rb-dim: rgba(255, 255, 255, 0.55);
  --rb-border: rgba(255, 255, 255, 0.08);
  --rb-hover: rgba(255, 255, 255, 0.12);
  position: fixed;
  inset: 0;
  z-index: 2000;
  overflow: hidden;
  user-select: none;
  color: var(--rb-fg);
  font-family: system-ui, -apple-system, 'Segoe UI', Roboto, 'PingFang SC', 'Microsoft YaHei', sans-serif;
}
.reader--bg-black { background: #0a0a0b; }
.reader--bg-gray { background: #2a2a2d; }
.reader--bg-white { background: #f5f5f5; }
.rb {
  position: absolute; top: 0; left: 0; right: 0; height: 56px; z-index: 10;
  display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 0 10px;
  background: rgba(10, 10, 12, 0.58);
  backdrop-filter: blur(16px) saturate(140%); -webkit-backdrop-filter: blur(16px) saturate(140%);
  border-bottom: 1px solid var(--rb-border);
  transition: transform 0.22s ease, opacity 0.22s ease;
}
.rb--hidden { transform: translateY(-100%); opacity: 0; pointer-events: none; }
.rb-side { display: flex; align-items: center; gap: 4px; min-width: 0; }
.rb-title { max-width: 34vw; font-size: 13px; font-weight: 500; letter-spacing: 0.01em; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; padding-left: 2px; }
.rb-counter { font-variant-numeric: tabular-nums; font-size: 12px; padding: 4px 10px; border-radius: 999px; background: rgba(255, 255, 255, 0.07); white-space: nowrap; margin-right: 2px; }
.rb-counter span { color: var(--rb-dim); }
.rbtn {
  display: inline-flex; align-items: center; justify-content: center;
  width: 40px; height: 40px; border: none; border-radius: 999px;
  background: transparent; color: inherit; cursor: pointer;
  transition: background 0.15s ease, transform 0.1s ease;
}
.rbtn:hover { background: var(--rb-hover); }
.rbtn:active { transform: scale(0.94); }
.rbtn:focus-visible, .rpct:focus-visible, .rthumb:focus-visible, .rbtn-ghost:focus-visible { outline: 2px solid #78baec; outline-offset: 2px; }
.rbtn--sm { width: 34px; height: 34px; }
.rbtn--on { background: rgba(255, 255, 255, 0.16); }
.rgroup { display: flex; align-items: center; gap: 2px; padding: 2px; border-radius: 999px; background: rgba(255, 255, 255, 0.06); }
.rpct { min-width: 52px; height: 34px; padding: 0 2px; border: none; border-radius: 999px; background: transparent; color: inherit; font-size: 12px; font-variant-numeric: tabular-nums; cursor: pointer; }
.rpct:hover { background: var(--rb-hover); }
.rpanel {
  position: absolute; top: 64px; right: 12px; z-index: 20;
  width: min(340px, calc(100vw - 24px));
  background: rgba(18, 18, 22, 0.92);
  backdrop-filter: blur(18px); -webkit-backdrop-filter: blur(18px);
  border: 1px solid var(--rb-border); border-radius: 16px;
  box-shadow: 0 18px 48px rgba(0, 0, 0, 0.5); overflow: hidden;
}
.rpanel--thumbs { bottom: 14px; display: flex; flex-direction: column; }
.rpanel-head { display: flex; align-items: center; justify-content: space-between; padding: 12px 12px 8px 16px; }
.rpanel-title { font-size: 13px; font-weight: 600; letter-spacing: 0.02em; }
.rthumbs { flex: 1; overflow-y: auto; padding: 4px 12px 12px; display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; }
.rthumb { position: relative; aspect-ratio: 3 / 4; padding: 0; border: 1px solid transparent; border-radius: 8px; background: rgba(255, 255, 255, 0.05); overflow: hidden; cursor: pointer; }
.rthumb img { width: 100%; height: 100%; object-fit: cover; display: block; }
.rthumb--on { border-color: #78baec; box-shadow: 0 0 0 1px rgba(120, 186, 236, 0.5); }
.rthumb-num { position: absolute; right: 4px; bottom: 4px; padding: 1px 5px; border-radius: 999px; background: rgba(0, 0, 0, 0.55); font-size: 10px; font-variant-numeric: tabular-nums; }
.rs { display: flex; flex-direction: column; gap: 6px; padding: 10px 16px 0; }
.rs-label { font-size: 12px; color: var(--rb-dim); }
.rs-seg { width: 100%; display: flex; }
.rs-seg-btn { flex: 1 1 0; min-width: 0; font-size: 12px; }
.rs-divider { height: 1px; background: var(--rb-border); margin: 12px 16px 0; }
.rs-switch { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 4px 16px; font-size: 12.5px; cursor: pointer; }
.rs-keys { padding: 12px 16px 0; font-size: 11px; line-height: 1.9; color: var(--rb-dim); }
.rs-keys kbd { font-family: ui-monospace, monospace; font-size: 10px; padding: 1px 5px; border-radius: 4px; background: rgba(255, 255, 255, 0.08); border: 1px solid var(--rb-border); }
.rs-link { display: flex; align-items: center; gap: 6px; margin: 12px 16px 16px; color: #78baec; font-size: 12px; text-decoration: none; }
.rs-link:hover { text-decoration: underline; }
.rprogress { position: absolute; left: 0; right: 0; bottom: 0; z-index: 30; height: 16px; display: flex; align-items: flex-end; cursor: pointer; touch-action: none; }
.rprogress-track { width: 100%; height: 2px; background: rgba(255, 255, 255, 0.15); transition: height 0.15s ease; }
.rprogress:hover .rprogress-track, .rprogress--on .rprogress-track { height: 5px; }
.rprogress-fill { height: 100%; background: #78baec; border-radius: 0 3px 3px 0; transition: width 0.12s linear; }
.rprogress-bubble { position: absolute; bottom: 16px; transform: translateX(-50%); padding: 2px 8px; border-radius: 6px; background: rgba(0, 0, 0, 0.85); font-size: 11px; font-variant-numeric: tabular-nums; white-space: nowrap; pointer-events: none; }
.rhotspot { position: absolute; top: 0; left: 0; right: 0; height: 36px; z-index: 4; }
.rscroll { position: absolute; inset: 0; overflow-y: auto; overflow-x: auto; -webkit-overflow-scrolling: touch; }
.rpage { display: flex; justify-content: center; content-visibility: auto; contain-intrinsic-size: auto 1400px; }
.rimg { display: block; max-width: none; }
.rimg--width { width: 100%; height: auto; max-width: 100%; }
.rimg--height { max-height: 100vh; max-width: 100vw; width: auto; height: auto; }
.rimg--original { width: auto; height: auto; }
.rsingle { position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; overflow: auto; touch-action: pan-x pan-y; }
.rsingle--zoomed .rzone { pointer-events: none; }
.rpages { display: flex; align-items: center; justify-content: center; transform-origin: center center; transition: transform 0.08s linear; cursor: grab; }
.rpages--rtl { flex-direction: row-reverse; }
.rzone { position: absolute; top: 0; bottom: 0; z-index: 2; }
.rzone--left { left: 0; width: 28%; }
.rzone--mid { left: 28%; right: 28%; }
.rzone--right { right: 0; width: 28%; }
.rcenter { position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; padding: 24px; text-align: center; }
.rmsg { display: flex; flex-direction: column; align-items: center; gap: 8px; font-size: 13px; color: var(--rb-fg); }
.rmsg-sub { max-width: 420px; font-size: 12px; color: var(--rb-dim); line-height: 1.6; }
.rmsg-actions { display: flex; gap: 8px; margin-top: 6px; }
.rnotice--btn {
  cursor: pointer;
  border: 1px solid rgba(120, 186, 236, 0.5);
  color: #cfe7ff;
  font-family: inherit;
}
.rnotice--btn:hover {
  background: rgba(30, 40, 55, 0.95);
}
.rnotice {
  position: absolute;
  left: 50%;
  top: 68px;
  transform: translateX(-50%);
  z-index: 25;
  max-width: min(520px, calc(100vw - 24px));
  padding: 8px 14px;
  border-radius: 999px;
  background: rgba(20, 20, 24, 0.92);
  border: 1px solid var(--rb-border);
  color: var(--rb-fg);
  font-size: 12px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.35);
}
.rbtn-ghost { border: 1px solid rgba(255, 255, 255, 0.25); background: rgba(255, 255, 255, 0.06); color: inherit; padding: 6px 14px; border-radius: 999px; font-size: 12px; cursor: pointer; transition: background 0.15s ease, border-color 0.15s ease; }
.rbtn-ghost:hover { background: rgba(255, 255, 255, 0.14); }
.rbtn-ghost--primary { background: #78baec; border-color: transparent; color: #08131f; font-weight: 600; }
.rbtn-ghost--primary:hover { background: #9bcdf5; }
.rbroken { display: flex; flex-direction: column; align-items: center; gap: 8px; padding: 32px 16px; color: rgba(255, 255, 255, 0.75); font-size: 12px; }
.rchapter-head {
  display: flex; align-items: center; justify-content: center; gap: 10px;
  width: fit-content; max-width: calc(100% - 32px); margin: 28px auto 14px; padding: 8px 14px;
  border-radius: 999px; border: 1px solid var(--rb-border); background: rgba(255, 255, 255, 0.07);
  color: var(--rb-dim); font-size: 12px;
}
.rchapter-num { color: #78baec; font-weight: 600; white-space: nowrap; }
.rchapter-title { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 60vw; }
.rfeed-foot {
  display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 12px;
  min-height: 140px; padding: 48px 16px 88px; color: var(--rb-dim); font-size: 13px; text-align: center;
}
.rfeed-hint { letter-spacing: 0.02em; }
.rfeed-error { color: #ffb4ab; }
.rend-card {
  width: min(460px, 100%); padding: 24px 20px; border-radius: 18px; text-align: center;
  border: 1px solid var(--rb-border); background: rgba(20, 20, 24, 0.86);
  box-shadow: 0 18px 48px rgba(0, 0, 0, 0.45); color: var(--rb-fg);
}
.rend-title { margin-bottom: 6px; font-size: 18px; font-weight: 600; line-height: 1.4; }
.rend-sub { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 12px; line-height: 1.6; color: var(--rb-dim); }
.rend-actions { display: flex; flex-wrap: wrap; justify-content: center; gap: 8px; margin-top: 18px; }
.rend-overlay {
  position: absolute; inset: 0; z-index: 40; display: flex; align-items: center; justify-content: center;
  padding: 20px; background: rgba(0, 0, 0, 0.55); backdrop-filter: blur(2px);
}
.rend-card .rbtn-ghost { min-height: 36px; padding: 8px 16px; }
@media (max-width: 600px) {
  .rb-title { max-width: 26vw; }
  .rb-counter { display: none; }
}
@media (prefers-reduced-motion: reduce) {
  * { transition: none !important; }
}
</style>

<route lang="yaml">
meta:
  layout: single
</route>
