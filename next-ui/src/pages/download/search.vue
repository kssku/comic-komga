<template>
  <v-container fluid class="pa-0 pa-sm-4">
    <!-- 搜索条件：窄屏纵向堆叠，宽屏一行 -->
    <v-card max-width="820px" class="mb-3 search-card">
      <v-card-text class="pb-2">
        <v-row dense align="end">
          <v-col cols="12" sm="3" md="3">
            <v-select
              v-model="source"
              :items="sources"
              item-title="displayName"
              item-value="id"
              :label="$formatMessage(fork.download.source)"
              density="comfortable"
              variant="outlined"
              hide-details
            />
          </v-col>
          <v-col cols="12" sm="6" md="6">
            <v-text-field
              v-model="keyword"
              :label="$formatMessage(fork.download.searchPlaceholder)"
              density="comfortable"
              variant="outlined"
              hide-details
              clearable
              prepend-inner-icon="i-mdi:magnify"
              @keydown.enter="search"
            />
          </v-col>
          <v-col cols="12" sm="3" md="3">
            <v-btn block color="primary" variant="flat" :loading="searching" @click="search">
              {{ $formatMessage(fork.download.searchAction) }}
            </v-btn>
          </v-col>
          <v-col cols="12" class="d-flex align-center pt-1">
            <v-switch
              v-model="chineseOnly"
              :label="$formatMessage(fork.download.chineseOnly)"
              density="compact"
              hide-details
              color="primary"
              class="flex-grow-0"
              @update:model-value="searched && search()"
            />
            <v-spacer />
            <v-switch
              v-model="hideDownloaded"
              :label="$formatMessage(fork.download.hideDownloaded)"
              density="compact"
              hide-details
              color="primary"
              class="flex-grow-0 ms-4"
            />
            <v-spacer />
            <v-switch
              v-model="batchMode"
              :label="$formatMessage(fork.download.batchMode)"
              density="compact"
              hide-details
              color="primary"
              class="flex-grow-0"
              @update:model-value="!batchMode && clearSelection()"
            />
          </v-col>
        </v-row>
      </v-card-text>
    </v-card>

    <!-- 结果工具条：计数 + 选择操作，滚动时吸顶 -->
    <div class="result-bar">
      <span class="text-caption text-medium-emphasis">{{ resultInfo }}</span>
      <span v-if="hiddenCount" class="text-caption text-medium-emphasis ms-2">
        · {{ $formatMessage(fork.download.hiddenCount, { n: hiddenCount }) }}
      </span>
      <v-spacer />
      <template v-if="batchMode && docs.length">
        <v-btn size="small" variant="text" @click="toggleSelectAll">
          {{
            allSelected
              ? $formatMessage(fork.download.clearSelection)
              : $formatMessage(fork.download.selectAll)
          }}
        </v-btn>
        <v-btn
          size="small"
          color="primary"
          variant="flat"
          class="ml-1"
          :disabled="!selected.length"
          :loading="batchEnqueueing"
          @click="enqueueSelected"
        >
          {{ enqueueSelectedLabel }}
        </v-btn>
      </template>
    </div>

    <!-- 首屏骨架 -->
    <v-row v-if="searching && !docs.length" dense>
      <v-col v-for="i in 6" :key="i" cols="6" sm="4" md="3" lg="2">
        <v-skeleton-loader type="image, article" />
      </v-col>
    </v-row>

    <EmptyStateSearchNoResults v-else-if="!visibleDocs.length && searched" />
    <v-empty-state
      v-else-if="!visibleDocs.length"
      icon="i-mdi:magnify"
      :title="$formatMessage(fork.download.searchTitle)"
      :text="$formatMessage(fork.download.searchHint)"
    />

    <v-row v-else dense>
      <v-col v-for="doc in visibleDocs" :key="doc.id" cols="6" sm="4" md="3" lg="2">
        <v-card
          variant="outlined"
          class="h-100 d-flex flex-column doc-card"
          :class="{ 'doc-card--picked': batchMode && isPicked(doc) }"
          @click="batchMode && togglePick(doc)"
        >
          <div class="cover-wrap">
            <img
              v-if="!broken[doc.id]"
              :src="coverUrl(doc)"
              class="cover"
              loading="lazy"
              decoding="async"
              alt=""
              @error="broken[doc.id] = true"
            />
            <div v-else class="cover cover--empty">
              <v-icon icon="i-mdi:image-off" size="28" />
            </div>
            <v-checkbox-btn
              v-if="batchMode"
              :model-value="isPicked(doc)"
              class="pick-box"
              color="primary"
              hide-details
              density="compact"
              @click.stop="togglePick(doc)"
            />
            <v-chip
              v-if="doc.downloaded || doc.queued"
              size="x-small"
              :color="doc.downloaded ? 'success' : 'info'"
              variant="flat"
              class="state-badge"
            >
              {{
                doc.downloaded
                  ? $formatMessage(fork.download.downloaded)
                  : $formatMessage(fork.download.enqueued)
              }}
            </v-chip>
          </div>
          <v-card-text class="pa-2 flex-grow-0">
            <div class="doc-name text-body-2">{{ doc.name }}</div>
            <div class="text-caption text-medium-emphasis text-truncate">
              <v-chip
                size="x-small"
                :color="doc.chinese ? 'primary' : undefined"
                :variant="doc.chinese ? 'flat' : 'tonal'"
                class="mr-1"
              >
                {{ doc.chinese ? $formatMessage(fork.download.chinese) : $formatMessage(fork.download.raw) }}
              </v-chip>
              {{ doc.category }}<span v-if="doc.pages"> · {{ doc.pages }}</span>
            </div>
          </v-card-text>
          <v-card-actions v-if="!batchMode" class="pa-2 pt-0">
            <v-btn
              block
              size="small"
              :color="doc.queued || doc.downloaded ? undefined : 'primary'"
              :variant="doc.queued || doc.downloaded ? 'tonal' : 'flat'"
              :disabled="doc.queued || doc.downloaded"
              @click="enqueue(doc)"
            >
              {{
                doc.downloaded
                  ? $formatMessage(fork.download.downloaded)
                  : doc.queued
                    ? $formatMessage(fork.download.enqueued)
                    : doc.isSeries
                      ? $formatMessage(fork.download.downloadSeries)
                      : $formatMessage(fork.download.download)
              }}
            </v-btn>
          </v-card-actions>
        </v-card>
      </v-col>
    </v-row>

    <!-- 无限滚动哨兵：进入视口自动加载下一页 -->
    <div v-if="docs.length" ref="sentinel" class="sentinel d-flex justify-center py-3">
      <v-progress-circular v-if="searching || hasMore" indeterminate size="22" />
      <span v-else class="text-caption text-medium-emphasis">
        {{ $formatMessage(fork.download.noMore) }}
      </span>
    </div>

    <v-snackbar v-model="snackbar" :timeout="2600">{{ snackbarText }}</v-snackbar>
  </v-container>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useIntl } from 'vue-intl'
import { apiJson, DOWNLOAD_API, type Doc } from '@/composables/download'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'

const intl = useIntl()

const source = ref('wnacg')
const sources = ref([{ id: 'wnacg', displayName: '绅士漫画（wnacg）' }])
const keyword = ref('')
const docs = ref<Doc[]>([])
const page = ref(1)
const hasMore = ref(false)
const searching = ref(false)
const searched = ref(false)
const chineseOnly = ref(true)
const resultInfo = ref('')
const broken = reactive<Record<string, boolean>>({})

// 批量选择
const hideDownloaded = ref(true)
const batchMode = ref(false)
// 用数组而不是 Set：模板里要 selected.length，Set 只有 size
const selected = ref<string[]>([])
const batchEnqueueing = ref(false)
// 已下载的默认隐藏：423k 本的库里，搜索结果大半是已入库的
const visibleDocs = computed(() =>
  hideDownloaded.value ? docs.value.filter((d) => !d.downloaded) : docs.value,
)
const hiddenCount = computed(() =>
  hideDownloaded.value ? docs.value.filter((d) => d.downloaded).length : 0,
)

const allSelected = computed(
  () => visibleDocs.value.length > 0 && visibleDocs.value.every((d) => selected.value.includes(d.id)),
)
const enqueueSelectedLabel = computed(() =>
  intl.formatMessage(fork.download.enqueueSelected, { n: selected.value.length }),
)

const snackbar = ref(false)
const snackbarText = ref('')

const sentinel = ref<HTMLElement | null>(null)
let observer: IntersectionObserver | null = null
// 哨兵在视口里但当时正在请求：等请求结束再补一次，否则无限滚动会卡住
let pendingLoad = false

function toast(text: string) {
  snackbarText.value = text
  snackbar.value = true
}

function isPicked(doc: Doc) {
  return selected.value.includes(doc.id)
}

function togglePick(doc: Doc) {
  if (doc.downloaded || doc.queued) return
  selected.value = isPicked(doc)
    ? selected.value.filter((id) => id !== doc.id)
    : [...selected.value, doc.id]
}

function toggleSelectAll() {
  if (allSelected.value) {
    clearSelection()
    return
  }
  selected.value = visibleDocs.value.filter((d) => !d.downloaded && !d.queued).map((d) => d.id)
}

function clearSelection() {
  selected.value = []
}

async function loadSources() {
  try {
    const list = await apiJson<Array<{ id: string; displayName: string }>>(`${DOWNLOAD_API}/sources`)
    if (list.length) sources.value = list
  } catch {
    // 保留默认
  }
}

async function fetchPage(p: number) {
  const data = await apiJson<{ total?: number; docs?: Doc[]; rawCount?: number }>(
    `${DOWNLOAD_API}/search/${source.value}?keyword=${encodeURIComponent(keyword.value)}&page=${p}` +
      `&chineseOnly=${chineseOnly.value}&preferChinese=true`,
  )
  const docs = data.docs || []
  return { docs, total: data.total || 0, rawCount: data.rawCount ?? docs.length }
}

// 请求序号：连点搜索 / 切源站时，只让最后一次的响应落地（旧响应直接丢）
let searchSeq = 0
async function search() {
  if (!keyword.value.trim()) return
  const seq = ++searchSeq
  pendingLoad = false
  page.value = 1
  searching.value = true
  resultInfo.value = intl.formatMessage(fork.download.searching)
  clearSelection()
  try {
    const data = await fetchPage(1)
    if (seq !== searchSeq) return
    docs.value = data.docs
    hasMore.value = data.rawCount >= 20
    searched.value = true
    resultInfo.value = data.total
      ? chineseOnly.value
        ? intl.formatMessage(fork.download.resultCountFiltered, { n: data.total })
        : intl.formatMessage(fork.download.resultCount, { n: data.total })
      : intl.formatMessage(fork.download.noResult)
  } catch {
    if (seq !== searchSeq) return
    resultInfo.value = intl.formatMessage(fork.download.searchFailed)
  } finally {
    if (seq === searchSeq) {
      searching.value = false
      // 搜索期间哨兵触发过 loadMore（被 pendingLoad 挡下）→ 补跑一次，否则无限滚动会卡住
      if (pendingLoad) {
        pendingLoad = false
        if (hasMore.value) void loadMore()
      }
    }
  }
}

async function loadMore() {
  if (!keyword.value.trim() || !hasMore.value) return
  if (searching.value) {
    pendingLoad = true
    return
  }
  const seq = searchSeq
  searching.value = true
  try {
    const next = page.value + 1
    const data = await fetchPage(next)
    if (seq !== searchSeq) return // 期间发起了新搜索，这页丢弃
    if (!data.rawCount) {
      hasMore.value = false
      return
    }
    page.value = next
    const seen = new Set(docs.value.map((d) => d.id))
    docs.value = [...docs.value, ...data.docs.filter((d) => !seen.has(d.id))]
    hasMore.value = data.rawCount >= 20
  } catch {
    if (seq === searchSeq) toast(intl.formatMessage(fork.download.loadFailed))
  } finally {
    if (seq === searchSeq) {
      searching.value = false
      if (pendingLoad) {
        pendingLoad = false
        if (hasMore.value) void loadMore()
      }
    }
  }
}

async function enqueue(doc: Doc) {
  const q = doc.name ? `?title=${encodeURIComponent(doc.name)}` : ''
  const path = doc.isSeries
    ? `${DOWNLOAD_API}/queue-series/${source.value}/${doc.id}${q}`
    : `${DOWNLOAD_API}/queue/${source.value}/${doc.id}${q}`
  try {
    await apiJson(path, { method: 'POST' })
    doc.queued = true
    toast(intl.formatMessage(doc.isSeries ? fork.download.seriesEnqueued : fork.download.enqueued))
  } catch {
    toast(intl.formatMessage(fork.download.enqueueFailed))
  }
}

/** 批量入队：一次请求，服务端逐条 submit 并去重 */
async function enqueueSelected() {
  const picked = visibleDocs.value.filter((d) => selected.value.includes(d.id) && !d.queued && !d.downloaded)
  if (!picked.length) {
    toast(intl.formatMessage(fork.download.batchEmpty))
    return
  }
  batchEnqueueing.value = true
  try {
    const res = await apiJson<{ enqueued: number; skipped: number }>(
      `${DOWNLOAD_API}/queue-batch/${source.value}`,
      {
        method: 'POST',
        body: JSON.stringify({
          items: picked.map((d) => ({ id: d.id, series: !!d.isSeries, name: d.name })),
        }),
      },
    )
    picked.forEach((d) => (d.queued = true))
    clearSelection()
    toast(
      intl.formatMessage(fork.download.batchResult, {
        ok: res.enqueued ?? picked.length,
        skip: res.skipped ?? 0,
      }),
    )
  } catch {
    toast(intl.formatMessage(fork.download.enqueueFailed))
  } finally {
    batchEnqueueing.value = false
  }
}

// 封面统一走服务端代理（按源选出口，失败回退正文首图）
function coverUrl(doc: Doc) {
  return `${DOWNLOAD_API}/cover/${source.value}/${doc.id}`
}

function observeSentinel() {
  observer?.disconnect()
  if (!sentinel.value) return
  observer = new IntersectionObserver(
    (entries) => {
      if (entries.some((e) => e.isIntersecting) && hasMore.value) loadMore()
    },
    { rootMargin: '400px' },
  )
  observer.observe(sentinel.value)
}

watch(sentinel, () => observeSentinel())
watch(source, () => searched.value && keyword.value.trim() && search())

onMounted(loadSources)
onBeforeUnmount(() => observer?.disconnect())
</script>

<style scoped>
.search-card {
  /* 宽屏才吸顶：窄屏搜索卡太高，吸顶会把结果全挡住 */
  @media (min-width: 960px) {
    position: sticky;
    top: 0;
    z-index: 3;
    backdrop-filter: blur(8px);
  }
}
.result-bar {
  display: flex;
  align-items: center;
  gap: 4px;
  min-height: 40px;
  margin-bottom: 4px;
}
.doc-card {
  transition:
    border-color 0.15s ease,
    box-shadow 0.15s ease;
}
.doc-card--picked {
  border-color: rgb(var(--v-theme-primary));
  box-shadow: 0 0 0 1px rgb(var(--v-theme-primary));
}
.cover-wrap {
  position: relative;
  aspect-ratio: 3 / 4;
  background: rgb(var(--v-theme-surface-variant));
  overflow: hidden;
}
.cover {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.cover--empty {
  display: flex;
  align-items: center;
  justify-content: center;
  opacity: 0.5;
}
.pick-box {
  position: absolute;
  top: 2px;
  left: 2px;
  background: rgba(var(--v-theme-surface), 0.85);
  border-radius: 50%;
}
.state-badge {
  position: absolute;
  top: 4px;
  right: 4px;
}
.doc-name {
  height: 2.7em;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}
.sentinel {
  min-height: 48px;
}
</style>
