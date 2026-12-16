<template>
  <TempDrawer v-model="model" location="end">
    <div v-if="job" class="pa-4">
      <div class="d-flex align-center mb-1">
        <span class="text-subtitle-1 text-truncate">{{ job.title || job.targetId }}</span>
      </div>
      <div class="text-caption text-medium-emphasis mb-4">
        {{ job.sourceId }} ·
        {{ job.kind === 'series' ? $formatMessage(fork.download.series) : $formatMessage(fork.download.singleBook) }}
        <span v-if="job.pages">
          · {{ job.pages }}
          {{
            job.kind === 'series'
              ? $formatMessage(fork.download.chaptersUnit)
              : $formatMessage(fork.download.pagesUnit)
          }}
        </span>
      </div>

      <div class="d-flex align-center ga-2 mb-2">
        <v-chip size="small" :color="stateColor(job.state)" variant="tonal">
          {{ stateLabel(job.state) }}
        </v-chip>
        <v-chip v-if="job.failedPages" size="small" color="error" variant="tonal">
          {{ $formatMessage(fork.job.pagesFailed, { n: job.failedPages }) }}
        </v-chip>
        <v-spacer />
        <span class="text-caption text-medium-emphasis">{{ percentText }}</span>
      </div>

      <v-progress-linear
        :model-value="percent"
        :color="job.state === 'Failed' ? 'error' : 'primary'"
        height="6"
        rounded
        class="mb-3"
      />

      <v-row dense class="text-caption mb-4">
        <v-col cols="6">
          <div class="text-medium-emphasis">{{ $formatMessage(fork.job.progress) }}</div>
          <div>{{ job.donePages || 0 }} / {{ job.pages || '?' }}</div>
        </v-col>
        <v-col cols="6">
          <div class="text-medium-emphasis">{{ $formatMessage(fork.job.size) }}</div>
          <div>{{ job.bytes ? (job.bytes / 1048576).toFixed(1) + ' MB' : '—' }}</div>
        </v-col>
        <v-col cols="6">
          <div class="text-medium-emphasis">{{ $formatMessage(fork.job.elapsed) }}</div>
          <div>{{ durationText(job) }}</div>
        </v-col>
        <v-col cols="6">
          <div class="text-medium-emphasis">{{ $formatMessage(fork.job.remaining) }}</div>
          <div>{{ etaText }}</div>
        </v-col>
      </v-row>

      <v-divider class="mb-3" />

      <div class="text-label-large mb-2">
        {{
          job.kind === 'series'
            ? $formatMessage(fork.download.chaptersUnit)
            : $formatMessage(fork.download.pagesUnit)
        }}
      </div>
      <div v-if="pages.length" class="page-grid mb-2">
        <div
          v-for="(st, i) in pages"
          :key="i"
          class="page-cell"
          :class="st === 1 ? 'ok' : st === 2 ? 'bad' : ''"
          :title="$formatMessage(fork.job.pageTitle, { n: i + 1, state: pageStateText(st) })"
        />
      </div>
      <div v-else class="text-caption text-medium-emphasis mb-2">
        {{ $formatMessage(fork.job.noPageData) }}
      </div>
      <div class="d-flex ga-3 text-caption text-medium-emphasis mb-4">
        <span><span class="legend ok" />{{ $formatMessage(fork.job.ok) }}</span>
        <span><span class="legend bad" />{{ $formatMessage(fork.job.bad) }}</span>
        <span><span class="legend" />{{ $formatMessage(fork.job.pending) }}</span>
      </div>

      <template v-if="failedPages.length">
        <v-divider class="mb-3" />
        <div class="text-label-large mb-2">
          {{ $formatMessage(fork.job.failedPagesTitle, { n: failedPages.length }) }}
        </div>
        <v-list density="compact" class="pa-0" max-height="160" style="overflow: auto">
          <v-list-item v-for="p in failedPages.slice(0, 20)" :key="p">
            <v-list-item-title class="text-body-2">
              {{ $formatMessage(fork.job.pageOnly, { n: p + 1 }) }}
            </v-list-item-title>
            <template #append>
              <span class="text-caption text-error">{{ errorLabel(job) }}</span>
            </template>
          </v-list-item>
        </v-list>
        <div v-if="failedPages.length > 20" class="text-caption text-medium-emphasis">
          {{ $formatMessage(fork.job.morePages, { n: failedPages.length - 20 }) }}
        </div>
      </template>

      <v-divider class="my-3" />

      <v-expansion-panels v-if="job.message" variant="accordion">
        <v-expansion-panel :title="$formatMessage(fork.job.rawError)">
          <v-expansion-panel-text>
            <div class="text-caption" style="white-space: pre-wrap">{{ job.message }}</div>
          </v-expansion-panel-text>
        </v-expansion-panel>
      </v-expansion-panels>

      <div class="d-flex ga-2 mt-3">
        <v-btn
          v-if="job.state === 'Failed'"
          size="small"
          color="primary"
          variant="flat"
          @click="$emit('retry', job)"
        >
          {{ $formatMessage(fork.job.retryWhole) }}
        </v-btn>
        <v-btn
          v-if="job.state === 'Queued' || job.state === 'Running'"
          size="small"
          variant="text"
          @click="$emit('cancel', job)"
        >
          {{ $formatMessage(fork.job.cancel) }}
        </v-btn>
      </div>
    </div>
  </TempDrawer>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useIntl } from 'vue-intl'
import { usePolling } from '@/composables/usePolling'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import {
  apiJson,
  DOWNLOAD_API,
  durationText,
  stateColor,
  stateLabel,
  type Job,
} from '@/composables/download'

const intl = useIntl()
const model = defineModel<boolean>({ default: false })
const props = defineProps<{ jobId: string | null }>()
defineEmits<{ retry: [Job]; cancel: [Job] }>()

const job = ref<Job | null>(null)
const pages = ref<number[]>([])

const percent = computed(() => {
  if (!job.value?.pages) return 0
  return Math.min(100, Math.round(((job.value.donePages || 0) / job.value.pages) * 100))
})
const percentText = computed(() => (job.value?.pages ? `${percent.value}%` : '—'))

const failedPages = computed(() => pages.value.map((s, i) => (s === 2 ? i : -1)).filter((i) => i >= 0))

const etaText = computed(() => {
  const j = job.value
  // 只有「正在跑」的任务才有剩余时间：结束的任务用 startedAt 算会算出几十小时
  if (j?.state !== 'Running' || !j.startedAt || !j.pages || !j.donePages) return '—'
  const elapsed = (Date.now() - new Date(j.startedAt).getTime()) / 1000
  if (elapsed <= 0) return '—'
  const perPage = elapsed / j.donePages
  const remain = Math.max(0, Math.round(perPage * (j.pages - j.donePages)))
  if (remain < 60) return `${remain}s`
  return `${Math.floor(remain / 60)}m${remain % 60}s`
})

function pageStateText(st: number) {
  if (st === 1) return intl.formatMessage(fork.job.ok)
  if (st === 2) return intl.formatMessage(fork.job.bad)
  return intl.formatMessage(fork.job.pending)
}

// 后端 error_kind：login_required / rate_limit / not_found / no_images / timeout / ssl / network / source_error / storage / db / legacy / unknown
function errorLabel(j: Job) {
  const map: Record<string, any> = {
    rate_limit: fork.job.errorRateLimit,
    login_required: fork.job.errorForbidden,
    timeout: fork.job.errorTimeout,
    ssl: fork.job.errorSsl,
    network: fork.job.errorNetwork,
    not_found: fork.job.errorNotFound,
    no_images: fork.job.errorNoImages,
    source_error: fork.job.errorSource,
    storage: fork.job.errorStorage,
    db: fork.job.errorDb,
  }
  if (j.errorKind && map[j.errorKind]) return intl.formatMessage(map[j.errorKind])
  const m = (j.message || '').toLowerCase()
  if (m.includes('429')) return intl.formatMessage(fork.job.errorRateLimit)
  if (m.includes('403')) return intl.formatMessage(fork.job.errorForbidden)
  if (m.includes('timeout') || m.includes('超时')) return intl.formatMessage(fork.job.errorTimeout)
  if (m.includes('404')) return intl.formatMessage(fork.job.errorNotFound)
  return intl.formatMessage(fork.job.errorGeneric)
}

async function load() {
  if (!props.jobId || !model.value) return
  try {
    const data = await apiJson<{ job: Job; pages: number[] }>(
      `${DOWNLOAD_API}/queue/${props.jobId}`,
    )
    job.value = data.job
    // 后端返回的是 "页号:状态" 编码后的数组，直接按状态序列使用
    pages.value = data.pages || []
  } catch {
    // 忽略轮询失败
  }
}

watch(model, (open) => {
  if (open) {
    job.value = null
    pages.value = []
  }
})

// 抽屉打开且选中任务时才轮询；关闭/卸载自动停（usePolling 负责清理）
usePolling(load, {
  interval: 2000,
  enabled: computed(() => model.value && !!props.jobId),
})

watch(
  () => props.jobId,
  () => {
    if (model.value) load()
  },
)
</script>

<style scoped>
.page-grid {
  display: grid;
  grid-template-columns: repeat(10, 1fr);
  gap: 3px;
}
.page-cell {
  aspect-ratio: 1;
  border-radius: 2px;
  background: rgba(var(--v-theme-on-surface), 0.12);
}
.page-cell.ok {
  background: rgb(var(--v-theme-success));
}
.page-cell.bad {
  background: rgb(var(--v-theme-error));
}
.legend {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 2px;
  margin-right: 4px;
  background: rgba(var(--v-theme-on-surface), 0.12);
}
.legend.ok {
  background: rgb(var(--v-theme-success));
}
.legend.bad {
  background: rgb(var(--v-theme-error));
}
</style>
