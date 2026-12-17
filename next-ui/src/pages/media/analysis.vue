<template>
  <v-container class="pa-4 k-page">
    <PageHeader
      :title="$formatMessage(fork.media.analysisTitle)"
      :subtitle="$formatMessage(fork.media.subtitle)"
      icon="i-mdi:chart-donut"
    >
      <AppButton
        variant="secondary"
        prepend-icon="i-mdi:refresh"
        :loading="reloading"
        @click="reloadCounts"
      >
        {{ $formatMessage(fork.media.refresh) }}
      </AppButton>
    </PageHeader>

    <!-- 概览 -->
    <v-card v-if="total !== undefined" variant="outlined" class="k-card k-section">
      <div class="d-flex flex-wrap align-center ga-2">
        <div class="text-title-medium">{{ $formatMessage(fork.media.overviewTitle) }}</div>
        <v-spacer />
        <span class="text-caption text-medium-emphasis">
          {{ $formatMessage(fork.media.analyzedRatio, { ready: counts.READY ?? 0, total }) }}
        </span>
      </div>
      <v-progress-linear
        :model-value="analyzedPercent"
        color="primary"
        height="8"
        rounded
      />
      <v-row dense>
        <v-col v-for="row in rows" :key="row.status" cols="6" sm="3">
          <StatCard
            :label="row.label"
            :value="counts[row.status] ?? '…'"
            :icon="row.icon"
            :badge="percentText(counts[row.status]) || undefined"
            :badge-tone="row.tone"
            :to="row.link"
          />
        </v-col>
      </v-row>
    </v-card>

    <!-- 策略说明 -->
    <InfoStrip>
      <div>{{ $formatMessage(fork.media.onDemand) }}</div>
      <div class="text-caption text-medium-emphasis mt-1">
        {{ $formatMessage(fork.media.costWarning) }}
      </div>
    </InfoStrip>

    <StatusStrip
      v-if="countsError"
      state="error"
      :message="$formatMessage(fork.media.countFailed)"
      :retry="reloadCounts"
      :retry-label="$formatMessage(fork.media.retry)"
    />

    <!-- 批量操作 -->
    <v-card variant="outlined" class="k-card k-section">
      <div class="text-title-medium">{{ $formatMessage(fork.media.batch) }}</div>
      <div class="d-flex flex-wrap align-center ga-3">
        <AppButton
          variant="primary"
          prepend-icon="i-mdi:play"
          :disabled="!counts.UNKNOWN"
          :loading="running === 'UNKNOWN'"
          @click="confirmBatch('UNKNOWN', intl.formatMessage(fork.media.unknown))"
        >
          {{ $formatMessage(fork.media.analyzeNext) }}
        </AppButton>
        <AppButton
          variant="secondary"
          prepend-icon="i-mdi:refresh"
          :disabled="!counts.ERROR"
          :loading="running === 'ERROR'"
          @click="confirmBatch('ERROR', intl.formatMessage(fork.media.error))"
        >
          {{ $formatMessage(fork.media.retryFailed) }}
        </AppButton>
        <v-spacer />
        <span class="text-caption text-medium-emphasis">
          {{ $formatMessage(fork.media.batchHint) }} · 内部任务队列 {{ analyzeTasks }}
        </span>
      </div>
    </v-card>

    <!-- 失败样本 -->
    <v-card v-if="failedSamples.length" variant="outlined" class="k-card k-section">
      <div class="text-title-medium">{{ $formatMessage(fork.media.recentFailures) }}</div>
      <v-list density="compact" class="pa-0">
        <v-list-item v-for="b in failedSamples" :key="b.id" :to="`/book/${b.id}`">
          <v-list-item-title class="text-body-2">{{ b.name }}</v-list-item-title>
          <v-list-item-subtitle class="text-caption">
            {{ b.seriesTitle || $formatMessage(fork.media.single) }} ·
            {{ b.media?.mediaProfile || $formatMessage(fork.media.unknownFormat) }}
          </v-list-item-subtitle>
        </v-list-item>
      </v-list>
    </v-card>

    <!-- 相关页面 -->
    <div class="d-flex flex-wrap align-center ga-2">
      <AppButton to="/media/missing-posters" variant="text" prepend-icon="i-mdi:image-off">
        {{ $formatMessage(fork.media.missingPosters) }}
      </AppButton>
      <AppButton to="/media/duplicate-files" variant="text" prepend-icon="i-mdi:file-multiple">
        {{ $formatMessage(fork.media.duplicateFiles) }}
      </AppButton>
      <AppButton to="/pipeline" variant="text" prepend-icon="i-mdi:pipe">
        流水线总览
      </AppButton>
    </div>

    <v-dialog v-model="dialog" max-width="480">
      <v-card>
        <v-card-title class="text-title-medium">{{ $formatMessage(fork.media.confirmTitle) }}</v-card-title>
        <v-card-text>
          {{ $formatMessage(fork.media.confirmBody, { label: dialogLabel }) }}
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <AppButton variant="text" @click="dialog = false">{{ $formatMessage(fork.media.cancel) }}</AppButton>
          <AppButton variant="primary" :loading="running !== ''" @click="runBatch">{{ $formatMessage(fork.media.start) }}</AppButton>
        </v-card-actions>
      </v-card>
    </v-dialog>

    <v-snackbar v-model="snackbar" :timeout="3000">{{ snackbarText }}</v-snackbar>
  </v-container>
</template>

<script lang="ts" setup>
import { computed, ref } from 'vue'
import { useIntl } from 'vue-intl'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import { komgaGetBooks } from '@/generated/openapi'
import { filterToQuery } from '@/functions/filter'
import { enrichRouteQuery } from '@/functions/router'
import { usePolling } from '@/composables/usePolling'
import { useTaskQueueStore } from '@/stores/task-queue'
import type { StatusTone } from '@/functions/status'
import PageHeader from '@/components/common/PageHeader.vue'
import StatCard from '@/components/common/StatCard.vue'
import InfoStrip from '@/components/common/InfoStrip.vue'
import StatusStrip from '@/components/common/StatusStrip.vue'
import AppButton from '@/components/common/AppButton.vue'

const intl = useIntl()
const taskStore = useTaskQueueStore()
const analyzeTasks = computed(() => taskStore.countByType?.AnalyzeBook ?? 0)

const statuses = ['UNKNOWN', 'READY', 'ERROR', 'UNSUPPORTED'] as const
type Status = (typeof statuses)[number]

const counts = ref<Record<string, number | undefined>>({})
const countsError = ref(false)
const reloading = ref(false)
const total = ref<number | undefined>(undefined)
const failedSamples = ref<Array<Record<string, any>>>([])
const running = ref<'' | Status>('')
const dialog = ref(false)
const dialogStatus = ref<Status>('UNKNOWN')
const dialogLabel = ref(intl.formatMessage(fork.media.unknown))
const snackbar = ref(false)
const snackbarText = ref('')

const statusMeta: Record<Status, { tone: StatusTone; icon: string }> = {
  UNKNOWN: { tone: 'warning', icon: 'i-mdi:help-circle-outline' },
  READY: { tone: 'success', icon: 'i-mdi:check-circle-outline' },
  ERROR: { tone: 'error', icon: 'i-mdi:alert-circle-outline' },
  UNSUPPORTED: { tone: 'neutral', icon: 'i-mdi:file-alert-outline' },
}

const rows = statuses.map((status) => ({
  status,
  label: {
    UNKNOWN: intl.formatMessage(fork.media.unknown),
    READY: intl.formatMessage(fork.media.ready),
    ERROR: intl.formatMessage(fork.media.error),
    UNSUPPORTED: intl.formatMessage(fork.media.unsupported),
  }[status],
  ...statusMeta[status],
  link: enrichRouteQuery(
    { name: '/libraries/[viewId]/books', params: { viewId: 'all' }, replace: true } as const,
    filterToQuery('mediaStatus', { v: [status], i: 'e' }),
  ),
}))

const analyzedPercent = computed(() => {
  if (!total.value) return 0
  return Math.round(((counts.value.READY ?? 0) / total.value) * 100)
})

function percentText(n: number | undefined) {
  if (total.value === undefined) return ''
  if (!total.value) return '0%'
  return `${(((n ?? 0) / total.value) * 100).toFixed(1)}%`
}

async function loadCounts() {
  // 四类计数并发请求，避免 4 个 RTT 串行
  const results = await Promise.all(
    statuses.map(async (status) => {
      try {
        const data = await komgaGetBooks({
          body: { condition: { allOf: [{ mediaStatus: { operator: 'is', value: status } }] } },
          query: { page: 0, size: 1 },
        })
        return data?.totalElements ?? 0
      } catch {
        return null
      }
    }),
  )
  countsError.value = results.some((r) => r === null)
  statuses.forEach((status, i) => {
    const v = results[i]
    if (v !== null) counts.value[status] = v
  })
  // 总数用四类之和，避免额外一次全库 count（41 万行的 count 很贵）
  total.value = statuses.reduce((sum, s) => sum + (counts.value[s] ?? 0), 0)
}

async function reloadCounts() {
  reloading.value = true
  try {
    await Promise.all([loadCounts(), loadFailedSamples()])
  } finally {
    reloading.value = false
  }
}

async function loadFailedSamples() {
  try {
    const data = await komgaGetBooks({
      body: { condition: { allOf: [{ mediaStatus: { operator: 'is', value: 'ERROR' } }] } },
      query: { page: 0, size: 5 },
    })
    failedSamples.value = (data?.content ?? []) as Array<Record<string, any>>
  } catch {
    failedSamples.value = []
  }
}

function confirmBatch(status: Status, label: string) {
  dialogStatus.value = status
  dialogLabel.value = label
  dialog.value = true
}

async function runBatch() {
  dialog.value = false
  running.value = dialogStatus.value
  try {
    const res = await fetch(
      `/api/v1/media-analysis/analyze-batch?status=${dialogStatus.value}&limit=50`,
      { method: 'POST', credentials: 'same-origin' },
    )
    if (!res.ok) throw new Error(`HTTP ${res.status}`)
    const data = (await res.json()) as { queued: number }
    snackbarText.value = data.queued
      ? intl.formatMessage(fork.media.queued, { n: data.queued })
      : intl.formatMessage(fork.media.noneMatched)
    snackbar.value = true
    await loadCounts()
  } catch {
    snackbarText.value = intl.formatMessage(fork.media.submitFailed)
    snackbar.value = true
  } finally {
    running.value = ''
  }
}

usePolling(
  async () => {
    await Promise.all([loadCounts(), loadFailedSamples()])
  },
  { interval: 15000, hiddenInterval: 60000 },
)
</script>

<route lang="yaml">
meta:
  requiresRole: ADMIN
</route>
