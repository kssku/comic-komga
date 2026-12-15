<template>
  <div class="ereader" :class="`ereader--${theme}`">
    <header class="rb" :class="{ 'rb--hidden': !barVisible }">
      <div class="rb-side">
        <button type="button" class="rbtn" aria-label="退出阅读" title="退出 (Esc)" @click="emit('exit')">
          <v-icon icon="i-mdi:arrow-left" size="22" />
        </button>
        <div class="rb-title">{{ chapterTitle || title }}</div>
        <div class="rb-counter">{{ currentIndex + 1 }} / {{ spine.length }}</div>
      </div>
      <div class="rb-side">
        <button type="button" class="rbtn" :disabled="currentIndex <= 0" title="上一章" @click="prevChapter">
          <v-icon icon="i-mdi:chevron-left" size="22" />
        </button>
        <button type="button" class="rbtn" :disabled="currentIndex >= spine.length - 1" title="下一章" @click="nextChapter">
          <v-icon icon="i-mdi:chevron-right" size="22" />
        </button>
        <div class="rgroup">
          <button type="button" class="rbtn rbtn--sm" :class="{ 'rbtn--on': tocOpen }" title="目录" @click="toggleToc">
            <v-icon icon="i-mdi:format-list-bulleted" size="20" />
          </button>
          <button type="button" class="rbtn rbtn--sm" :class="{ 'rbtn--on': settingsOpen }" title="阅读设置" @click="toggleSettings">
            <v-icon icon="i-mdi:tune-variant" size="20" />
          </button>
        </div>
        <button type="button" class="rbtn" title="全屏" @click="toggleFullscreen">
          <v-icon icon="i-mdi:fullscreen" size="20" />
        </button>
      </div>
    </header>

    <!-- 目录 -->
    <aside v-if="tocOpen" class="rpanel rpanel--toc" @click.stop>
      <header class="rpanel-head">
        <span class="rpanel-title">目录</span>
        <button type="button" class="rbtn rbtn--sm" title="关闭" @click="tocOpen = false">
          <v-icon icon="i-mdi:close" size="18" />
        </button>
      </header>
      <div class="rtoc">
        <button
          v-for="(t, i) in tocFlat"
          :key="i"
          type="button"
          class="rtoc-item"
          :class="{ 'rtoc-item--on': t.index === currentIndex }"
          @click="jumpToc(t)"
        >
          {{ t.title }}
        </button>
        <div v-if="!tocFlat.length" class="rtoc-empty">这本书没有目录</div>
      </div>
    </aside>

    <!-- 设置 -->
    <section v-if="settingsOpen" class="rpanel rpanel--settings" @click.stop>
      <header class="rpanel-head">
        <span class="rpanel-title">阅读设置</span>
        <button type="button" class="rbtn rbtn--sm" title="关闭" @click="settingsOpen = false">
          <v-icon icon="i-mdi:close" size="18" />
        </button>
      </header>
      <div class="rs">
        <div class="rs-label">主题</div>
        <v-btn-toggle v-model="theme" mandatory divided density="compact" variant="tonal" color="primary" class="rs-seg">
          <v-btn value="day" class="rs-seg-btn">日间</v-btn>
          <v-btn value="sepia" class="rs-seg-btn">复古</v-btn>
          <v-btn value="night" class="rs-seg-btn">夜间</v-btn>
        </v-btn-toggle>
      </div>
      <div class="rs">
        <div class="rs-label">字号</div>
        <div class="efont">
          <button type="button" class="rbtn-ghost" @click="fontStep(-1)">A−</button>
          <span class="efont-val">{{ fontSizePct }}%</span>
          <button type="button" class="rbtn-ghost" @click="fontStep(1)">A＋</button>
        </div>
      </div>
      <div class="rs-divider" />
      <div class="rs-keys">
        <kbd>←</kbd> <kbd>→</kbd> 翻页 · <kbd>空格</kbd> 下一页 · <kbd>Esc</kbd> 退出<br />
        章节末尾继续按下一页进入下一章；点击目录跳章节
      </div>
      <a :href="classicUrl" target="_blank" rel="noopener" class="rs-link">
        <v-icon icon="i-mdi:open-in-new" size="14" />
        用经典阅读器打开
      </a>
    </section>

    <div v-if="!barVisible" class="rhotspot" @click="barVisible = true" />

    <div v-if="error" class="rcenter">
      <div class="rmsg">
        <v-icon icon="i-mdi:alert-circle-outline" size="28" />
        <div>{{ error }}</div>
        <div class="rmsg-actions">
          <button type="button" class="rbtn-ghost" @click="load">重试</button>
          <button type="button" class="rbtn-ghost" @click="emit('exit')">返回</button>
        </div>
      </div>
    </div>
    <div v-else-if="loading" class="rcenter">
      <v-progress-circular indeterminate color="white" size="32" />
    </div>
    <div v-else-if="!spine.length" class="rcenter">
      <div class="rmsg">
        <v-icon icon="i-mdi:book-open-page-variant-outline" size="28" />
        <div>EPUB 解析失败：没有 readingOrder</div>
        <div class="rmsg-actions">
          <button type="button" class="rbtn-ghost" @click="emit('exit')">返回</button>
        </div>
      </div>
    </div>

    <iframe
      v-show="!error && !loading && spine.length"
      ref="frameEl"
      class="eframe"
      :src="currentUrl"
      :title="chapterTitle || title"
      allow="fullscreen"
      @load="onFrameLoad"
    />

    <div
      v-if="spine.length && !error && !loading"
      class="rprogress"
      :class="{ 'rprogress--on': seeking }"
      @pointerdown="onProgressDown"
    >
      <div class="rprogress-track">
        <div class="rprogress-fill" :style="{ width: progressPct + '%' }" />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { apiJson } from '@/functions/api'
import { ApiBaseUrl } from '@/api/base'

interface EpubLink {
  href?: string | null
  type?: string | null
  title?: string | null
  children?: EpubLink[]
}
interface ManifestResp {
  readingOrder?: EpubLink[]
  toc?: EpubLink[]
  metadata?: { title?: string }
}
interface EPubPosition {
  href?: string
  type?: string
  title?: string
  locations?: { progression?: number; position?: number; totalProgression?: number }
}
interface PositionsResp {
  total?: number
  positions?: EPubPosition[]
}
interface SpineItem {
  fileName: string
  type: string
  url: string
  title: string
}
interface TocItem {
  title: string
  index: number
  fragment: string
}

const props = defineProps<{
  bookId: string
  title: string
  incognito: boolean
}>()
const emit = defineEmits<{ (e: 'exit'): void }>()

const SETTINGS_KEY = 'komga.nextui.epubreader'
const THEMES = {
  day: { bg: '#ffffff', fg: '#1a1a1a', link: '#005ed3' },
  sepia: { bg: '#f4ecd8', fg: '#5b4636', link: '#7a4e00' },
  night: { bg: '#121214', fg: '#c8c8cc', link: '#78baec' },
} as const

const loading = ref(true)
const error = ref('')
const spine = ref<SpineItem[]>([])
const tocFlat = ref<TocItem[]>([])
const positions = ref<Array<EPubPosition & { fileName: string }>>([])
const currentIndex = ref(0)
const chapterRatio = ref(0)
const tocOpen = ref(false)
const settingsOpen = ref(false)
const barVisible = ref(true)
const frameEl = ref<HTMLIFrameElement | null>(null)
const seeking = ref(false)

const theme = ref<keyof typeof THEMES>('day')
const fontSizePct = ref(100)

try {
  const raw = localStorage.getItem(SETTINGS_KEY)
  if (raw) {
    const s = JSON.parse(raw) as { theme?: keyof typeof THEMES; fontSizePct?: number }
    if (s.theme && s.theme in THEMES) theme.value = s.theme
    if (typeof s.fontSizePct === 'number') fontSizePct.value = Math.min(200, Math.max(70, s.fontSizePct))
  }
} catch {
  /* 忽略 */
}

watch(
  [theme, fontSizePct],
  ([t, f]) => {
    try {
      localStorage.setItem(SETTINGS_KEY, JSON.stringify({ theme: t, fontSizePct: f }))
    } catch {
      /* 忽略 */
    }
    injectStyle()
  },
)

const chapterTitle = computed(() => spine.value[currentIndex.value]?.title || '')
const currentUrl = computed(() => spine.value[currentIndex.value]?.url || 'about:blank')
const classicUrl = computed(
  () => `${ApiBaseUrl.noSlash}/classic/book/${encodeURIComponent(props.bookId)}/read-epub?incognito=${props.incognito}`,
)
const progressPct = computed(() => {
  const n = spine.value.length
  if (!n) return 0
  return Math.min(100, Math.max(0, ((currentIndex.value + chapterRatio.value) / n) * 100))
})

function toFileName(href: string | null | undefined): string {
  if (!href) return ''
  let path = href
  try {
    path = new URL(href, window.location.origin).pathname
  } catch {
    /* 相对路径 */
  }
  const i = path.indexOf('/resource/')
  let rel = i >= 0 ? path.slice(i + '/resource/'.length) : path
  try {
    rel = decodeURIComponent(rel)
  } catch {
    /* 保留原样 */
  }
  return rel.replace(/^\/+/, '')
}

function resourceUrl(fileName: string) {
  return `/api/v1/books/${encodeURIComponent(props.bookId)}/resource/${fileName
    .split('/')
    .map((s) => encodeURIComponent(s))
    .join('/')}`
}

function iframeParts() {
  const frame = frameEl.value
  if (!frame) return null
  try {
    const doc = frame.contentDocument
    const win = frame.contentWindow
    if (!doc || !win) return null
    return { doc, win }
  } catch {
    return null
  }
}

function flattenToc(list: EpubLink[], out: TocItem[] = []): TocItem[] {
  for (const l of list) {
    const href = l.href ?? ''
    const fi = href.indexOf('#')
    const path = fi >= 0 ? href.slice(0, fi) : href
    const fragment = fi >= 0 ? href.slice(fi + 1) : ''
    const fileName = toFileName(path)
    const index = spine.value.findIndex((s) => s.fileName === fileName)
    if (l.title || index >= 0) out.push({ title: l.title || `第 ${out.length + 1} 节`, index, fragment })
    if (l.children?.length) flattenToc(l.children, out)
  }
  return out
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const bid = encodeURIComponent(props.bookId)
    const manifest = await apiJson<ManifestResp>(`/api/v1/books/${bid}/manifest/epub`)
    spine.value = (manifest.readingOrder ?? [])
      .map((l, i) => {
        const fn = toFileName(l.href)
        return {
          fileName: fn,
          type: l.type || 'application/xhtml+xml',
          url: fn ? resourceUrl(fn) : '',
          title: l.title || `第 ${i + 1} 节`,
        }
      })
      .filter((s) => s.fileName)
    tocFlat.value = flattenToc(manifest.toc ?? [])

    const pos = await apiJson<PositionsResp>(`/api/v1/books/${bid}/positions`)
    positions.value = (pos.positions ?? []).map((p) => ({
      ...p,
      fileName: toFileName(p.href) || (p.href ?? ''),
    }))

    // 恢复上一次的阅读进度（progression API）
    try {
      const res = await fetch(`/api/v1/books/${bid}/progression`, { credentials: 'same-origin' })
      if (res.ok) {
        const prog = (await res.json()) as { locator?: EPubPosition }
        const loc = prog.locator
        if (loc?.href) {
          const fn = toFileName(loc.href) || loc.href
          const idx = spine.value.findIndex((s) => s.fileName === fn)
          if (idx >= 0) {
            currentIndex.value = idx
            pendingRatio = Number(loc.locations?.progression ?? 0)
          }
        }
      }
    } catch {
      /* 无历史进度 */
    }
  } catch (e) {
    error.value = `加载 EPUB 失败：${(e as Error)?.message ?? e}`
  } finally {
    loading.value = false
  }
}

// ─── iframe 注入 / 事件 / 恢复位置 ────────────────────────────────────────────
let pendingRatio: number | null = null
let pendingFragment = ''

function injectStyle() {
  const p = iframeParts()
  if (!p) return
  const { doc } = p
  let style = doc.getElementById('komga-reader-style') as HTMLStyleElement | null
  if (!style) {
    style = doc.createElement('style')
    style.id = 'komga-reader-style'
    ;(doc.head || doc.documentElement).appendChild(style)
  }
  const c = THEMES[theme.value]
  style.textContent = `
    html, body { background: ${c.bg} !important; color: ${c.fg} !important; font-size: ${fontSizePct.value}% !important; line-height: 1.6; }
    a { color: ${c.link} !important; }
    img, svg { max-width: 100% !important; height: auto !important; }
  `
}

function onFrameScroll() {
  const p = iframeParts()
  if (!p) return
  const max = p.doc.documentElement.scrollHeight - p.win.innerHeight
  chapterRatio.value = max > 0 ? Math.min(1, Math.max(0, p.win.scrollTop / max)) : 0
  scheduleProgressionSave()
}

function onDocClick(e: MouseEvent) {
  const target = e.target as Element | null
  const a = target?.closest?.('a')
  if (!a) return
  const href = a.getAttribute('href') || ''
  if (!href || href.startsWith('#')) return
  try {
    const u = new URL(href, pBase())
    if (u.origin !== window.location.origin) {
      e.preventDefault()
      window.open(u.toString(), '_blank', 'noopener')
    }
  } catch {
    /* 忽略 */
  }
}

function pBase(): string {
  const p = iframeParts()
  try {
    return p?.win.location.href || window.location.href
  } catch {
    return window.location.href
  }
}

function onFrameLoad() {
  const p = iframeParts()
  if (!p) return
  const { doc, win } = p
  // iframe 内点链接跳到另一个资源时，同步 currentIndex
  try {
    const fn = toFileName(win.location.pathname)
    const idx = spine.value.findIndex((s) => s.fileName === fn)
    if (idx >= 0 && idx !== currentIndex.value) {
      currentIndex.value = idx
      pendingRatio = null
    }
  } catch {
    /* 忽略 */
  }
  injectStyle()
  const d = doc as Document & { __komgaBound?: boolean }
  if (!d.__komgaBound) {
    d.__komgaBound = true
    doc.addEventListener('keydown', onKeydown)
    doc.addEventListener('touchstart', onFrameTouchStart, { passive: true })
    doc.addEventListener('touchend', onFrameTouchEnd, { passive: true })
    doc.addEventListener('click', onDocClick, true)
    win.addEventListener('scroll', onFrameScroll, { passive: true })
  }
  if (pendingFragment) {
    const frag = pendingFragment
    pendingFragment = ''
    requestAnimationFrame(() => {
      try {
        doc.getElementById(frag)?.scrollIntoView()
      } catch {
        /* 忽略 */
      }
    })
  } else if (pendingRatio != null) {
    const r = pendingRatio
    pendingRatio = null
    requestAnimationFrame(() => {
      try {
        const max = doc.documentElement.scrollHeight - win.innerHeight
        win.scrollTo(0, Math.max(0, r) * Math.max(0, max))
      } catch {
        /* 忽略 */
      }
    })
  }
  scheduleProgressionSave()
}

// 触摸滑动（iframe 内）
let touchStart: { x: number; y: number } | null = null
function onFrameTouchStart(e: TouchEvent) {
  if (!e.touches.length) return
  touchStart = { x: e.touches[0]!.clientX, y: e.touches[0]!.clientY }
}
function onFrameTouchEnd(e: TouchEvent) {
  if (!touchStart || !e.changedTouches.length) return
  const dx = e.changedTouches[0]!.clientX - touchStart.x
  const dy = e.changedTouches[0]!.clientY - touchStart.y
  touchStart = null
  if (Math.abs(dx) < 50 || Math.abs(dx) < Math.abs(dy)) return
  if (dx < 0) nextPage()
  else prevPage()
}

// ─── 导航 ────────────────────────────────────────────────────────────────────
function nextChapter() {
  if (currentIndex.value >= spine.value.length - 1) return
  pendingRatio = 0
  chapterRatio.value = 0
  currentIndex.value += 1
}
function prevChapter() {
  if (currentIndex.value <= 0) return
  pendingRatio = 0
  chapterRatio.value = 0
  currentIndex.value -= 1
}

function nextPage() {
  const p = iframeParts()
  if (p) {
    const max = p.doc.documentElement.scrollHeight - p.win.innerHeight
    if (max > 4 && p.win.scrollTop < max - 8) {
      p.win.scrollBy({ top: Math.max(200, Math.round(p.win.innerHeight * 0.9)), behavior: 'smooth' })
      return
    }
  }
  nextChapter()
}
function prevPage() {
  const p = iframeParts()
  if (p && p.win.scrollTop > 8) {
    p.win.scrollBy({ top: -Math.max(200, Math.round(p.win.innerHeight * 0.9)), behavior: 'smooth' })
    return
  }
  prevChapter()
}

function jumpToc(t: TocItem) {
  tocOpen.value = false
  if (t.index < 0) return
  if (t.index === currentIndex.value) {
    if (t.fragment) {
      const p = iframeParts()
      try {
        p?.doc.getElementById(t.fragment)?.scrollIntoView()
      } catch {
        /* 忽略 */
      }
    }
    return
  }
  pendingRatio = null
  pendingFragment = t.fragment
  currentIndex.value = t.index
}

// ─── 进度（Readium progression API）──────────────────────────────────────────
let saveTimer: ReturnType<typeof setTimeout> | undefined
let lastSavedKey = ''

function scheduleProgressionSave() {
  if (props.incognito || !spine.value.length) return
  clearTimeout(saveTimer)
  saveTimer = setTimeout(() => void saveProgression(), 1000)
}

function pickPosition(fileName: string, ratio: number) {
  const cands = positions.value.filter((p) => p.fileName === fileName)
  if (!cands.length) return null
  let best = cands[0]!
  let bestDiff = Infinity
  for (const c of cands) {
    const d = Math.abs((c.locations?.progression ?? 0) - ratio)
    if (d < bestDiff) {
      bestDiff = d
      best = c
    }
  }
  return best
}

async function saveProgression() {
  if (props.incognito || !spine.value.length) return
  const item = spine.value[currentIndex.value]
  if (!item) return
  const pos = pickPosition(item.fileName, chapterRatio.value)
  if (!pos) return
  const prog = pos.locations?.progression ?? chapterRatio.value
  const total =
    pos.locations?.totalProgression ?? (currentIndex.value + prog) / Math.max(1, spine.value.length)
  const key = `${item.fileName}|${prog}`
  if (key === lastSavedKey) return
  const body = {
    modified: new Date().toISOString(),
    device: { id: 'komga-nextui', name: 'Komga next-ui' },
    locator: {
      href: item.fileName,
      type: pos.type || item.type,
      title: pos.title || item.title || undefined,
      locations: {
        progression: prog,
        position: pos.locations?.position,
        totalProgression: total,
      },
    },
  }
  try {
    const res = await fetch(`/api/v1/books/${encodeURIComponent(props.bookId)}/progression`, {
      method: 'PUT',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
      keepalive: true,
    })
    if (res.ok) lastSavedKey = key
  } catch {
    /* 保存失败下次再试 */
  }
}

watch(currentIndex, () => {
  scheduleProgressionSave()
})

// ─── 进度条（按章节比例跳转）──────────────────────────────────────────────────
function onProgressDown(e: PointerEvent) {
  const el = e.currentTarget as HTMLElement
  const rect = el.getBoundingClientRect()
  const ratio = Math.min(1, Math.max(0, (e.clientX - rect.left) / rect.width))
  const n = spine.value.length
  if (!n) return
  const pos = Math.min(n - 0.0001, Math.max(0, ratio * n))
  const idx = Math.floor(pos)
  pendingRatio = pos - idx
  currentIndex.value = idx
  seeking.value = false
}

// ─── 键盘 / 面板 / 全屏 ──────────────────────────────────────────────────────
function onKeydown(e: KeyboardEvent) {
  if (e.ctrlKey || e.metaKey || e.altKey) return
  if (e.key === 'Escape') {
    if (settingsOpen.value) settingsOpen.value = false
    else if (tocOpen.value) tocOpen.value = false
    else emit('exit')
    return
  }
  if (settingsOpen.value || tocOpen.value) return
  switch (e.key) {
    case 'ArrowRight':
    case 'PageDown':
    case ' ':
      e.preventDefault()
      nextPage()
      break
    case 'ArrowLeft':
    case 'PageUp':
      e.preventDefault()
      prevPage()
      break
  }
}

function toggleToc() {
  tocOpen.value = !tocOpen.value
  if (tocOpen.value) settingsOpen.value = false
}
function toggleSettings() {
  settingsOpen.value = !settingsOpen.value
  if (settingsOpen.value) tocOpen.value = false
}
function fontStep(delta: number) {
  fontSizePct.value = Math.min(200, Math.max(70, fontSizePct.value + delta * 10))
}
async function toggleFullscreen() {
  try {
    if (document.fullscreenElement) await document.exitFullscreen()
    else await document.documentElement.requestFullscreen()
  } catch {
    /* 忽略 */
  }
}

onMounted(() => {
  window.addEventListener('keydown', onKeydown)
  void load()
})

onBeforeUnmount(() => {
  clearTimeout(saveTimer)
  void saveProgression()
  window.removeEventListener('keydown', onKeydown)
})
</script>

<style scoped>
.ereader {
  position: fixed;
  inset: 0;
  z-index: 2000;
  overflow: hidden;
  color: #fff;
  font-family: system-ui, -apple-system, 'Segoe UI', Roboto, 'PingFang SC', 'Microsoft YaHei', sans-serif;
}
.ereader--day { background: #ffffff; }
.ereader--sepia { background: #f4ecd8; }
.ereader--night { background: #121214; }
.rb {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 56px;
  z-index: 10;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 0 10px;
  background: rgba(10, 10, 12, 0.62);
  backdrop-filter: blur(16px) saturate(140%);
  -webkit-backdrop-filter: blur(16px) saturate(140%);
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  transition: transform 0.22s ease, opacity 0.22s ease;
}
.rb--hidden {
  transform: translateY(-100%);
  opacity: 0;
  pointer-events: none;
}
.rb-side {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
}
.rb-title {
  max-width: 34vw;
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.rb-counter {
  font-variant-numeric: tabular-nums;
  font-size: 12px;
  padding: 4px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.07);
  white-space: nowrap;
}
.rbtn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 40px;
  height: 40px;
  border: none;
  border-radius: 999px;
  background: transparent;
  color: #fff;
  cursor: pointer;
  transition: background 0.15s ease, transform 0.1s ease;
}
.rbtn:disabled {
  opacity: 0.35;
  cursor: default;
}
.rbtn:hover:not(:disabled) {
  background: rgba(255, 255, 255, 0.12);
}
.rbtn:active:not(:disabled) {
  transform: scale(0.94);
}
.rbtn--sm {
  width: 34px;
  height: 34px;
}
.rbtn--on {
  background: rgba(255, 255, 255, 0.16);
}
.rgroup {
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 2px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.06);
}
.rpanel {
  position: absolute;
  top: 64px;
  right: 12px;
  z-index: 20;
  width: min(340px, calc(100vw - 24px));
  background: rgba(18, 18, 22, 0.92);
  backdrop-filter: blur(18px);
  -webkit-backdrop-filter: blur(18px);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 16px;
  box-shadow: 0 18px 48px rgba(0, 0, 0, 0.5);
  overflow: hidden;
  color: #fff;
}
.rpanel--toc {
  bottom: 14px;
  display: flex;
  flex-direction: column;
}
.rpanel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 12px 8px 16px;
}
.rpanel-title {
  font-size: 13px;
  font-weight: 600;
}
.rtoc {
  flex: 1;
  overflow-y: auto;
  padding: 4px 8px 12px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.rtoc-item {
  text-align: left;
  border: none;
  background: transparent;
  color: rgba(255, 255, 255, 0.85);
  padding: 8px 10px;
  border-radius: 8px;
  font-size: 12.5px;
  cursor: pointer;
}
.rtoc-item:hover {
  background: rgba(255, 255, 255, 0.08);
}
.rtoc-item--on {
  background: rgba(120, 186, 236, 0.18);
  color: #cfe7ff;
}
.rtoc-empty {
  padding: 16px;
  font-size: 12px;
  opacity: 0.6;
  text-align: center;
}
.rs {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px 16px 0;
}
.rs-label {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.55);
}
.rs-seg {
  width: 100%;
  display: flex;
}
.rs-seg-btn {
  flex: 1 1 0;
  min-width: 0;
  font-size: 12px;
}
.efont {
  display: flex;
  align-items: center;
  gap: 10px;
}
.efont-val {
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  min-width: 44px;
  text-align: center;
}
.rs-divider {
  height: 1px;
  background: rgba(255, 255, 255, 0.08);
  margin: 12px 16px 0;
}
.rs-keys {
  padding: 12px 16px 0;
  font-size: 11px;
  line-height: 1.9;
  color: rgba(255, 255, 255, 0.55);
}
.rs-keys kbd {
  font-family: ui-monospace, monospace;
  font-size: 10px;
  padding: 1px 5px;
  border-radius: 4px;
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.08);
}
.rs-link {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 12px 16px 16px;
  color: #78baec;
  font-size: 12px;
  text-decoration: none;
}
.rbtn-ghost {
  border: 1px solid rgba(255, 255, 255, 0.25);
  background: rgba(255, 255, 255, 0.06);
  color: inherit;
  padding: 6px 14px;
  border-radius: 999px;
  font-size: 12px;
  cursor: pointer;
}
.rbtn-ghost:hover {
  background: rgba(255, 255, 255, 0.14);
}
.rhotspot {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 36px;
  z-index: 4;
}
.eframe {
  position: absolute;
  inset: 0;
  z-index: 1;
  width: 100%;
  height: 100%;
  border: 0;
  background: transparent;
}
.rcenter {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  text-align: center;
  z-index: 2;
}
.rmsg {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}
.rmsg-actions {
  display: flex;
  gap: 8px;
  margin-top: 6px;
}
.rprogress {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 30;
  height: 16px;
  display: flex;
  align-items: flex-end;
  cursor: pointer;
  touch-action: none;
}
.rprogress-track {
  width: 100%;
  height: 2px;
  background: rgba(120, 120, 130, 0.35);
  transition: height 0.15s ease;
}
.rprogress:hover .rprogress-track {
  height: 5px;
}
.rprogress-fill {
  height: 100%;
  background: #78baec;
  border-radius: 0 3px 3px 0;
  transition: width 0.12s linear;
}
@media (prefers-reduced-motion: reduce) {
  * {
    transition: none !important;
  }
}
</style>
