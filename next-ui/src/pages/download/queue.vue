<template>
  <v-container fluid class="pa-0 pa-sm-4 h-100 h-sm-auto">
    <v-alert
      v-if="stale"
      type="warning"
      variant="tonal"
      density="compact"
      class="mb-2"
    >
      {{ $formatMessage(fork.download.stale) }}{{
        lastSuccessAt
          ? $formatMessage(fork.metrics.lastSuccess, { time: new Date(lastSuccessAt).toLocaleTimeString() })
          : ''
      }}
    </v-alert>

    <v-card
      v-if="pendingUploads || stuckUploads || failedUploads"
      variant="tonal"
      class="mb-2"
    >
      <v-card-text class="py-2">
        <div class="d-flex align-center">
          <v-icon icon="i-mdi:cloud-upload" size="small" class="me-2" />
          <span class="text-body-2">
            {{ $formatMessage(fork.download.uploadPending, { n: pendingUploads }) }}
          </span>
          <span v-if="stuckUploads" class="text-caption text-warning ms-4">
            {{ $formatMessage(fork.download.uploadStuck, { n: stuckUploads }) }}
          </span>
          <span v-if="failedUploads" class="text-caption text-error ms-4">
            {{ $formatMessage(fork.download.uploadFailed, { n: failedUploads }) }}
          </span>
          <span v-if="uploadStatus.cd2UploadCount >= 0" class="text-caption text-medium-emphasis ms-4">
            {{ $formatMessage(fork.download.cd2QueueOnly, { n: uploadStatus.cd2UploadCount }) }}
          </span>
          <v-chip
            v-if="uploadStatus.uploadPaused"
            size="x-small"
            color="warning"
            variant="flat"
            class="ms-4"
          >
            {{ $formatMessage(fork.download.uploadPaused) }}
          </v-chip>
          <v-spacer />
          <span class="text-caption text-medium-emphasis">
            {{ $formatMessage(fork.download.uploadHint) }}
          </span>
        </div>
        <div
          v-for="p in uploadStatus.pending.slice(0, 3)"
          :key="p.rel"
          class="text-caption text-medium-emphasis mt-1 text-truncate"
        >
          · {{ p.rel }}
        </div>
      </v-card-text>
    </v-card>

    <v-card v-if="queueStats" variant="tonal" class="mb-2">
      <v-card-text class="py-2 d-flex align-center flex-wrap ga-4">
        <span class="text-body-2">
          <span class="text-warning">●</span>
          {{ $formatMessage(fork.download.statsRunning, { n: queueStats.running }) }}
        </span>
        <span class="text-body-2">
          <span class="text-medium-emphasis">●</span>
          {{ $formatMessage(fork.download.statsQueued, { n: queueStats.queued }) }}
        </span>
        <span class="text-body-2">
          <span class="text-success">●</span>
          {{ $formatMessage(fork.download.statsDone, { n: queueStats.done }) }}
          <span v-if="queueStats.done24h" class="text-medium-emphasis ml-1">
            · {{ $formatMessage(fork.download.statsDone24h, { n: queueStats.done24h }) }}
          </span>
        </span>
        <span class="text-body-2">
          <span class="text-error">●</span>
          {{ $formatMessage(fork.download.statsFailed, { n: queueStats.failed }) }}
        </span>
        <span v-if="queueStats.cancelled" class="text-body-2 text-medium-emphasis">
          ● {{ $formatMessage(fork.download.statsCancelled, { n: queueStats.cancelled }) }}
        </span>
        <v-chip v-if="queueStats.paused" size="x-small" color="warning" variant="flat">
          {{ $formatMessage(fork.download.queuePaused) }}
        </v-chip>
      </v-card-text>
    </v-card>

    <v-card v-if="runningJobs.length" variant="tonal" class="mb-2">
      <v-card-text class="py-2">
        <div class="text-label-large mb-2">{{ $formatMessage(fork.download.runningSection) }}</div>
        <div class="d-flex flex-wrap ga-3">
          <div
            v-for="job in runningJobs.slice(0, 6)"
            :key="job.id"
            class="running-card"
            @click="openDetail(job)"
          >
            <div class="d-flex align-center mb-1">
              <span class="text-body-2 text-truncate" style="max-width: 220px">
                {{ job.title || job.targetId }}
              </span>
              <v-spacer />
              <span class="text-caption text-medium-emphasis ms-2">
                {{ job.donePages }}/{{ job.pages }}
              </span>
              <v-btn
                icon="i-mdi:close"
                size="x-small"
                variant="text"
                density="comfortable"
                class="ms-1"
                :title="$formatMessage(fork.download.cancel)"
                @click.stop="doCancel(job)"
              />
            </div>
            <div class="seg-bar mb-1">
              <span class="seg-done" :style="{ width: pct(job.donePages, job.pages) }" />
              <span class="seg-fail" :style="{ width: pct(job.failedPages, job.pages) }" />
            </div>
            <div class="d-flex align-center text-caption text-medium-emphasis">
              <span>{{ speedText(job) }}</span>
              <v-spacer />
              <span>{{ etaText(job) }}</span>
            </div>
          </div>
        </div>
      </v-card-text>
    </v-card>

    <v-card v-if="queueStats && queueStats.failed" variant="tonal" class="mb-2">
      <v-card-text class="py-2">
        <div class="text-label-large mb-2">{{ $formatMessage(fork.download.failGroups) }}</div>
        <div
          v-for="[kind, n] in sortedFailKinds"
          :key="kind"
          class="d-flex align-center ga-3 mb-1"
        >
          <v-chip size="x-small" variant="flat" :color="kindColor(kind)">{{ kindLabel(kind) }}</v-chip>
          <span class="text-body-2">{{ n }}</span>
          <v-spacer />
          <v-btn
            v-if="kind !== 'login_required' && kind !== 'not_found'"
            size="x-small"
            variant="text"
            @click="retryByKind(kind)"
          >
            {{ $formatMessage(fork.download.retryGroup) }}
          </v-btn>
          <span v-else class="text-caption text-medium-emphasis">
            {{ $formatMessage(fork.download.retryUseless) }}
          </span>
        </div>
      </v-card-text>
    </v-card>

    <v-card v-if="integrityStatus.checked" variant="tonal" class="mb-2">
      <v-card-text class="py-2 d-flex align-center">
        <v-icon icon="i-mdi:shield-check" size="small" class="me-2" />
        <span class="text-body-2">
          {{ $formatMessage(fork.download.integrityChecked, { n: integrityStatus.checked }) }}
        </span>
        <span
          v-if="integrityStatus.missingCount"
          class="text-caption text-error ms-4"
        >
          {{ $formatMessage(fork.download.integrityMissing, { n: integrityStatus.missingCount }) }}
        </span>
        <span
          v-if="integrityStatus.corruptCount"
          class="text-caption text-warning ms-4"
        >
          {{ $formatMessage(fork.download.integrityCorrupt, { n: integrityStatus.corruptCount }) }}
        </span>
        <v-spacer />
        <span class="text-caption text-medium-emphasis">
          {{ $formatMessage(fork.download.integrityHint) }}
        </span>
      </v-card-text>
    </v-card>

    <template v-if="mdAndUp">
    <v-data-table-server
      v-model="selected"
      :headers="headers"
      :items="tableItems"
      :items-length="tableTotal"
      :loading="tableLoading"
      :page="page"
      :items-per-page="itemsPerPage"
      item-value="id"
      show-select
      select-strategy="page"
      fixed-header
      mobile-breakpoint="md"
      density="compact"
      class="text-body-2"
      @update:page="onPageChange"
      @update:items-per-page="onPerPageChange"
    >
      <template #top>
        <v-toolbar flat density="comfortable">
          <v-toolbar-title class="text-subtitle-1">
            <v-icon start icon="i-mdi:download" size="x-small" color="medium-emphasis" />
            {{ $formatMessage(fork.download.queue) }}
          </v-toolbar-title>

          <v-spacer />
          <v-btn-toggle
            v-model="stateFilter"
            mandatory
            density="compact"
            variant="text"
            divided
            class="me-2"
            @update:model-value="reloadTable"
          >
            <v-btn v-for="f in filterOptions" :key="f.value" :value="f.value" size="small">
              {{ f.title }}
            </v-btn>
          </v-btn-toggle>
          <v-btn
            v-if="selected.length"
            size="small"
            variant="text"
            prepend-icon="i-mdi:refresh"
            @click="retrySelected"
          >
            {{ $formatMessage(fork.download.retry) }} {{ selected.length }}
          </v-btn>
          <v-btn
            size="small"
            variant="text"
            :color="queueStats?.paused ? 'warning' : undefined"
            :prepend-icon="queueStats?.paused ? 'i-mdi:play' : 'i-mdi:pause'"
            :loading="pauseBusy"
            @click="togglePause"
          >
            {{
              queueStats?.paused
                ? $formatMessage(fork.download.resumeQueue)
                : $formatMessage(fork.download.pauseQueue)
            }}
          </v-btn>
          <v-btn size="small" variant="text" @click="confirmCleanup('Failed,Cancelled')">{{ $formatMessage(fork.download.clearFailed) }}</v-btn>
          <v-btn size="small" variant="text" @click="confirmCleanup('Done')">{{ $formatMessage(fork.download.clearDone) }}</v-btn>
          <v-btn size="small" variant="text" icon="i-mdi:refresh" @click="loadQueue" />
        </v-toolbar>
      </template>

      <template #no-data>
        <v-empty-state
          icon="i-mdi:download-off"
          :title="$formatMessage(fork.download.queueEmpty)"
          :text="$formatMessage(fork.download.queueEmptyHint)"
        />
      </template>

      <template #[`item.state`]="{ item }">
        <v-chip size="small" :color="stateColor(item.state)" variant="tonal">
          {{ stateText(item.state) }}
        </v-chip>
      </template>

      <template #[`item.title`]="{ item }">
        <div class="d-flex align-center ga-2">
          <a class="text-body-2 text-truncate detail-link" style="max-width: 420px" @click="openDetail(item)">
            {{ item.title || item.targetId }}
          </a>
        </div>
        <div class="text-caption text-medium-emphasis">
          {{ item.sourceId }} ·
          {{ item.kind === 'series' ? $formatMessage(fork.download.series) : $formatMessage(fork.download.singleBook) }}
          <span v-if="item.pages">
            · {{ item.pages }}
            {{
              item.kind === 'series'
                ? $formatMessage(fork.download.chaptersUnit)
                : $formatMessage(fork.download.pagesUnit)
            }}
          </span>
        </div>
      </template>

      <template #[`item.progress`]="{ item }">
        <div v-if="item.pages" class="d-flex align-center ga-2">
          <v-progress-linear
            :model-value="Math.round(((item.donePages || 0) / item.pages) * 100)"
            :color="item.state === 'Failed' ? 'error' : item.state === 'Done' ? 'success' : 'primary'"
            height="4"
            rounded
            class="flex-grow-1"
            style="min-width: 60px"
          />
          <span class="text-caption text-medium-emphasis" style="min-width: 44px">
            {{ item.donePages || 0 }}/{{ item.pages }}
          </span>
        </div>
        <span v-else class="text-caption text-medium-emphasis">—</span>
      </template>

      <template #[`item.bytes`]="{ item }">
        <span class="text-caption">{{ item.bytes ? (item.bytes / 1048576).toFixed(1) + ' MB' : '—' }}</span>
      </template>

      <template #[`item.duration`]="{ item }">
        <span class="text-caption">{{ durationText(item) }}</span>
      </template>

      <template #[`item.message`]="{ item }">
        <span class="text-caption text-error">{{ truncate(item.message, 40) }}</span>
      </template>

      <template #[`item.actions`]="{ item }">
        <v-menu location="bottom end">
          <template #activator="{ props }">
            <v-btn v-bind="props" size="small" variant="text" icon="i-mdi:dots-vertical" />
          </template>
          <v-list density="compact">
            <v-list-item prepend-icon="i-mdi:information-outline" :title="$formatMessage(fork.download.viewDetails)" @click="openDetail(item)" />
            <v-list-item
              v-if="item.state === 'Failed'"
              prepend-icon="i-mdi:refresh"
              :title="$formatMessage(fork.download.retry)"
              @click="doRetry(item)"
            />
            <v-list-item
              v-if="item.state === 'Queued' || item.state === 'Running'"
              prepend-icon="i-mdi:close"
              :title="$formatMessage(fork.download.cancel)"
              @click="doCancel(item)"
            />
            <v-list-item prepend-icon="i-mdi:content-copy"
              :title="$formatMessage(fork.download.copyJobId)"
              @click="copyId(item)"
            />
          </v-list>
        </v-menu>
      </template>
    </v-data-table-server>
    </template>

    <!-- 移动端：表格在窄屏会挤成一团，改成卡片列表 -->
    <v-card v-else variant="flat">
      <v-toolbar flat density="comfortable">
        <v-toolbar-title class="text-subtitle-1">
          <v-icon start icon="i-mdi:download" size="x-small" color="medium-emphasis" />
          {{ $formatMessage(fork.download.queue) }}
        </v-toolbar-title>
        <v-spacer />
        <v-btn
          size="small"
          variant="text"
          :icon="queueStats?.paused ? 'i-mdi:play' : 'i-mdi:pause'"
          :loading="pauseBusy"
          @click="togglePause"
        />
        <v-btn size="small" variant="text" icon="i-mdi:refresh" @click="loadTable" />
      </v-toolbar>
      <div class="px-3 pb-2">
        <v-select
          v-model="stateFilter"
          :items="filterOptions"
          density="compact"
          variant="outlined"
          hide-details
          @update:model-value="reloadTable"
        />
      </div>

      <v-empty-state
        v-if="!tableItems.length && !tableLoading"
        icon="i-mdi:download-off"
        :title="$formatMessage(fork.download.queueEmpty)"
        :text="$formatMessage(fork.download.queueEmptyHint)"
      />

      <div
        v-for="item in tableItems"
        :key="item.id"
        class="mob-row"
        @click="openDetail(item)"
      >
        <div class="d-flex align-center ga-2">
          <v-chip size="x-small" class="flex-shrink-0" :color="stateColor(item.state)" variant="tonal">
            {{ stateText(item.state) }}
          </v-chip>
          <span class="text-body-2 mob-title">{{ item.title || item.targetId }}</span>
        </div>
        <div class="text-caption text-medium-emphasis mt-1">
          {{ item.sourceId }} ·
          {{ item.kind === 'series' ? $formatMessage(fork.download.series) : $formatMessage(fork.download.singleBook) }}
          <span v-if="item.pages">
            · {{ item.donePages || 0 }}/{{ item.pages }}
            {{
              item.kind === 'series'
                ? $formatMessage(fork.download.chaptersUnit)
                : $formatMessage(fork.download.pagesUnit)
            }}
          </span>
          <span v-if="item.bytes"> · {{ (item.bytes / 1048576).toFixed(1) }} MB</span>
          <span> · {{ durationText(item) }}</span>
        </div>
        <v-progress-linear
          v-if="item.pages"
          class="mt-1"
          height="4"
          rounded
          :model-value="Math.round(((item.donePages || 0) / item.pages) * 100)"
          :color="item.state === 'Failed' ? 'error' : item.state === 'Done' ? 'success' : 'primary'"
        />
        <div v-if="item.state === 'Failed' && item.message" class="text-caption text-error mt-1">
          {{ truncate(item.message, 60) }}
        </div>
      </div>

      <div class="d-flex align-center justify-center pa-3 ga-3">
        <v-btn size="small" variant="text" :disabled="page <= 1" @click="onPageChange(page - 1)">
          {{ $formatMessage(fork.download.prevPage) }}
        </v-btn>
        <span class="text-caption text-medium-emphasis">{{ page }} / {{ maxPage }}</span>
        <v-btn size="small" variant="text" :disabled="page >= maxPage" @click="onPageChange(page + 1)">
          {{ $formatMessage(fork.download.nextPage) }}
        </v-btn>
      </div>
    </v-card>

    <JobDetail
      v-model="detailOpen"
      :job-id="detailId"
      @retry="(j) => doRetry(j)"
      @cancel="(j) => doCancel(j)"
    />

    <v-dialog v-model="confirmOpen" max-width="420">
      <v-card>
        <v-card-title class="text-subtitle-1">{{ $formatMessage(fork.download.confirmClear) }}</v-card-title>
        <v-card-text>{{ confirmText }}</v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn variant="text" @click="confirmOpen = false">{{ $formatMessage(fork.download.cancel) }}</v-btn>
          <v-btn color="error" variant="flat" @click="doCleanup">{{ $formatMessage(fork.download.clearFailed) }}</v-btn>
        </v-card-actions>
      </v-card>
    </v-dialog>

    <v-snackbar v-model="snackbar" :timeout="2500">{{ snackbarText }}</v-snackbar>
  </v-container>
</template>

<style scoped>
.running-card {
  min-width: 240px;
  flex: 1 1 240px;
  max-width: 320px;
  padding: 8px 10px;
  border-radius: 8px;
  background: rgba(var(--v-theme-surface-variant), 0.35);
  cursor: pointer;
}
.running-card:hover {
  background: rgba(var(--v-theme-surface-variant), 0.6);
}
.seg-bar {
  display: flex;
  height: 6px;
  border-radius: 3px;
  overflow: hidden;
  background: rgba(var(--v-theme-on-surface), 0.12);
}
.seg-done {
  background: rgb(var(--v-theme-success));
}
.seg-fail {
  background: rgb(var(--v-theme-error));
}

.mob-row {
  padding: 10px 12px;
  border-top: 1px solid rgba(var(--v-theme-on-surface), 0.08);
  cursor: pointer;
}
.mob-row:active {
  background: rgba(var(--v-theme-on-surface), 0.05);
}
.mob-title {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.detail-link {
  cursor: pointer;
  text-decoration: none;
}
.detail-link:hover {
  color: rgb(var(--v-theme-primary));
  text-decoration: underline;
}
</style>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useDisplay } from 'vuetify'
import { useIntl } from 'vue-intl'
import JobDetail from '@/components/download/JobDetail.vue'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import {
  apiJson,
  DOWNLOAD_API,
  durationText,
  stateColor,
  truncate,
  useDownloadQueue,
  type Job,
} from '@/composables/download'

const intl = useIntl()
const { mdAndUp } = useDisplay()

const {
  jobs,
  stats,
  stale,
  lastSuccessAt,
  uploadStatus,
  queueStats,
  speeds,
  retryByKind,
  setQueuePaused,
  integrityStatus,
  loadQueue,
  retry,
  retryMany,
  cancel,
  cleanup,
} = useDownloadQueue()

const selected = ref<string[]>([])
// 单状态筛选：服务端分页按状态查，'all' 表示不过滤
const stateFilter = ref<string>('all')
const filterOptions = computed(() => [
  { title: intl.formatMessage(fork.download.allStates), value: 'all' },
  { title: intl.formatMessage(fork.download.running), value: 'Running' },
  { title: intl.formatMessage(fork.download.queued), value: 'Queued' },
  { title: intl.formatMessage(fork.download.done), value: 'Done' },
  { title: intl.formatMessage(fork.download.failed), value: 'Failed' },
])

// 服务端分页（/queue 只回最近 100 条，历史完成/失败要靠它翻）
const tableItems = ref<Job[]>([])
const tableTotal = ref(0)
const tableLoading = ref(false)
const page = ref(1)
const itemsPerPage = ref(50)
let tableTimer: ReturnType<typeof setTimeout> | undefined
const maxPage = computed(() => Math.max(1, Math.ceil(tableTotal.value / itemsPerPage.value)))

// 请求序号：翻页/切筛选很快时，只让最后一次响应落地
let tableSeq = 0
async function loadTable() {
  const seq = ++tableSeq
  tableLoading.value = true
  try {
    const state = stateFilter.value === 'all' ? '' : stateFilter.value
    const d = await apiJson<{ items: Job[]; total: number }>(
      `${DOWNLOAD_API}/queue/page?state=${encodeURIComponent(state)}` +
        `&limit=${itemsPerPage.value}&offset=${(page.value - 1) * itemsPerPage.value}`,
    )
    if (seq !== tableSeq) return
    tableItems.value = d.items || []
    tableTotal.value = d.total || 0
    // 轮询刷新后，已不在当前页的选择清掉（否则批量重试会打到看不见的行）
    const ids = new Set(tableItems.value.map((j) => j.id))
    selected.value = selected.value.filter((id) => ids.has(id))
    // 总数变少（清理/重试后常见）导致当前页超界 → 退回最后一页
    const maxP = Math.max(1, Math.ceil(tableTotal.value / itemsPerPage.value))
    if (page.value > maxP) {
      page.value = maxP
      void loadTable()
    }
  } catch {
    // 保留旧数据，避免翻页时闪空
  } finally {
    if (seq === tableSeq) tableLoading.value = false
  }
}

function reloadTable() {
  page.value = 1
  selected.value = []
  void loadTable()
}

function onPageChange(p: number) {
  page.value = p
  selected.value = []
  void loadTable()
}

function onPerPageChange(n: number) {
  itemsPerPage.value = n
  page.value = 1
  void loadTable()
}

// 轮询更新到队列统计后，延迟刷新当前页（合并成一次请求）；
// 统计没变就不刷，避免每 5s 让表格闪一次 loading
let statsSig = ''
watch(
  queueStats,
  (v) => {
    const sig = v ? JSON.stringify(v) : ''
    if (sig === statsSig) return
    statsSig = sig
    clearTimeout(tableTimer)
    tableTimer = setTimeout(() => void loadTable(), 800)
  },
  { immediate: true },
)

const headers = computed(() => [
  { title: intl.formatMessage(fork.download.status), key: 'state', sortable: true, width: 108 },
  { title: intl.formatMessage(fork.download.title), key: 'title', sortable: false, minWidth: 280 },
  { title: intl.formatMessage(fork.download.progress), key: 'progress', sortable: false, width: 150 },
  {
    title: intl.formatMessage(fork.download.size),
    key: 'bytes',
    sortable: true,
    width: 100,
    align: 'end' as const,
  },
  {
    title: intl.formatMessage(fork.download.duration),
    key: 'duration',
    sortable: true,
    width: 90,
    align: 'end' as const,
  },
  { title: '', key: 'actions', sortable: false, width: 48 },
])

const pauseBusy = ref(false)

async function togglePause() {
  if (pauseBusy.value) return
  pauseBusy.value = true
  const next = !queueStats.value?.paused
  try {
    await setQueuePaused(next)
    toast(
      intl.formatMessage(next ? fork.download.queuePausedToast : fork.download.queueResumedToast),
    )
  } catch {
    toast(intl.formatMessage(fork.download.queuePauseFailed))
  } finally {
    pauseBusy.value = false
  }
}

const snackbar = ref(false)
const snackbarText = ref('')
const confirmOpen = ref(false)
const confirmText = ref('')
const confirmState = ref('')
const detailOpen = ref(false)
const detailId = ref<string | null>(null)

function stateText(state: string) {
  const map: Record<string, { id: string; defaultMessage: string; description: string }> = {
    Running: fork.download.running,
    Queued: fork.download.queued,
    Done: fork.download.done,
    Failed: fork.download.failed,
    Cancelled: fork.download.cancelled,
  }
  const msg = map[state]
  return msg ? intl.formatMessage(msg) : state
}

function kindLabel(kind: string) {
  const map: Record<string, any> = {
    login_required: fork.download.errLoginRequired,
    rate_limit: fork.download.errRateLimit,
    not_found: fork.download.errNotFound,
    network: fork.download.errNetwork,
    legacy: fork.download.errLegacy,
    unknown: fork.download.errUnknown,
  }
  return intl.formatMessage(map[kind] ?? fork.download.errUnknown)
}

function kindColor(kind: string) {
  if (kind === 'network') return 'warning'
  if (kind === 'unknown' || kind === 'legacy') return 'secondary'
  return 'error'
}

// 表头统计统一用后端 stats（唯一事实源），避免与列表长度不一致
const headStats = computed(() =>
  queueStats.value ?? {
    running: stats.value.running,
    queued: stats.value.queued,
    done: stats.value.done,
    failed: stats.value.failed,
  },
)

const runningJobs = computed(() => jobs.value.filter((j) => j.state === 'Running'))

// 失败分类按数量从多到少，先看大头
const sortedFailKinds = computed(() =>
  Object.entries(queueStats.value?.byErrorKind ?? {}).sort((a, b) => b[1] - a[1]),
)

function pct(n: number | undefined, total: number | undefined) {
  if (!total) return '0%'
  return `${Math.min(100, Math.round(((n ?? 0) / total) * 100))}%`
}

function speedText(job: Job) {
  const s = speeds.value[job.id] ?? 0
  if (s <= 0) return intl.formatMessage(fork.download.speedPending)
  return intl.formatMessage(fork.download.speedPages, { n: s.toFixed(1) })
}

function etaText(job: Job) {
  const s = speeds.value[job.id] ?? 0
  const left = (job.pages ?? 0) - (job.donePages ?? 0) - (job.failedPages ?? 0)
  if (left <= 0) return intl.formatMessage(fork.download.packing)
  if (s <= 0) return '—'
  const sec = Math.round(left / s)
  return intl.formatMessage(fork.download.eta, { n: sec })
}

const pendingUploads = computed(() => uploadStatus.value.counts.uploading ?? 0)
const stuckUploads = computed(() => uploadStatus.value.counts.stuck ?? 0)
const failedUploads = computed(() => uploadStatus.value.counts.failed ?? 0)

function openDetail(job: Job) {
  detailId.value = job.id
  detailOpen.value = true
}

function toast(text: string) {
  snackbarText.value = text
  snackbar.value = true
}

async function doRetry(job: Job) {
  try {
    await retry(job)
    toast(intl.formatMessage(fork.download.requeued))
  } catch {
    toast(intl.formatMessage(fork.download.retryFailed))
  }
}

async function doCancel(job: Job) {
  try {
    await cancel(job)
  } catch {
    toast(intl.formatMessage(fork.download.cancelFailed))
  }
}

async function retrySelected() {
  // 只有失败的任务能重试；完成/运行中的勾选直接忽略
  const failedIds = tableItems.value
    .filter((j) => selected.value.includes(j.id) && j.state === 'Failed')
    .map((j) => j.id)
  const n = failedIds.length
  if (!n) {
    toast(intl.formatMessage(fork.download.retryNone))
    return
  }
  try {
    await retryMany(failedIds)
    toast(intl.formatMessage(fork.download.retried, { n }))
  } catch {
    toast(intl.formatMessage(fork.download.retryFailed))
  } finally {
    selected.value = []
  }
}

function confirmCleanup(state: string) {
  confirmState.value = state
  confirmText.value =
    state === 'Done'
      ? intl.formatMessage(fork.download.confirmClearDone)
      : intl.formatMessage(fork.download.confirmClearFailed)
  confirmOpen.value = true
}

async function doCleanup() {
  confirmOpen.value = false
  try {
    const n = await cleanup(confirmState.value)
    toast(intl.formatMessage(fork.download.cleared, { n }))
  } catch {
    toast(intl.formatMessage(fork.download.cleanupFailed))
  }
}

// 首屏：队列列表 + 当前分页
loadTable()
onBeforeUnmount(() => clearTimeout(tableTimer))

async function copyId(job: Job) {
  try {
    await navigator.clipboard.writeText(job.id)
    toast(intl.formatMessage(fork.download.copiedJobId))
  } catch {
    toast(intl.formatMessage(fork.download.copyFailed))
  }
}
</script>
