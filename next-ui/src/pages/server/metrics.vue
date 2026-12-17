<template>
  <v-container class="pa-3 pa-sm-4 k-page">
    <PageHeader
      :title="$formatMessage(fork.metrics.title)"
      :subtitle="$formatMessage(fork.metrics.subtitle)"
      icon="i-mdi:chart-line"
    />
    <EmptyStateNetworkError v-if="error" />

    <v-skeleton-loader v-else-if="!data" type="article@4" />

    <template v-else>
      <StatusStrip
        v-if="stale"
        state="stale"
        :message="staleMessage"
      />

      <v-alert
        v-if="alerts.length"
        :type="alerts.some((a) => a.level === 'error') ? 'error' : 'warning'"
        variant="tonal"
        density="compact"
      >
        <div v-for="a in alerts" :key="a.text" class="text-body-2">· {{ a.text }}</div>
      </v-alert>

      <v-row dense>
        <!-- 系统 -->
        <v-col cols="12" md="6">
          <v-card height="100%" variant="outlined">
            <v-card-text>
              <div class="text-title-medium mb-3">{{ $formatMessage(fork.metrics.system) }}</div>
              <v-row dense>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.cpu) }}</div>
                  <div class="text-title-large">{{ pct(current.cpu) }}</div>
                </v-col>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.load1m) }}</div>
                  <div class="text-title-large">{{ num(current.load1m, 2) }}</div>
                </v-col>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.memory) }}</div>
                  <div class="text-title-large">
                    {{ mb(current.memUsed) }} <span class="text-caption">/ {{ mb(current.memTotal) }}</span>
                  </div>
                </v-col>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">
                    {{ $formatMessage(fork.metrics.disk) }}
                    <v-icon v-if="diskLow" icon="i-mdi:alert" size="x-small" color="warning" />
                  </div>
                  <div class="text-title-large">
                    {{ gb(current.diskFree) }}
                    <span class="text-caption">{{ $formatMessage(fork.metrics.available) }}</span>
                  </div>
                </v-col>
              </v-row>
              <div class="mt-3" style="height: 28px">
                <ServerMetricsSparkline :values="series.cpu || []" color="primary" />
              </div>
            </v-card-text>
          </v-card>
        </v-col>

        <!-- JVM -->
        <v-col cols="12" md="6">
          <v-card height="100%" variant="outlined">
            <v-card-text>
              <div class="text-title-medium mb-3">{{ $formatMessage(fork.metrics.jvm) }}</div>
              <v-row dense>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.heap) }}</div>
                  <div class="text-title-large">
                    {{ mb(current.heapUsed) }} <span class="text-caption">/ {{ mb(current.heapMax) }}</span>
                  </div>
                </v-col>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.threads) }}</div>
                  <div class="text-title-large">{{ num(current.threads, 0) }}</div>
                </v-col>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.gc) }}</div>
                  <div class="text-title-large">
                    {{ num(current.gcCount, 0) }}
                    <span class="text-caption"
                      >{{ $formatMessage(fork.metrics.times) }} / {{ ms(current.gcTimeMs) }}</span
                    >
                  </div>
                </v-col>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.uptime) }}</div>
                  <div class="text-title-large">{{ uptime }}</div>
                </v-col>
              </v-row>
              <div class="mt-3" style="height: 28px">
                <ServerMetricsSparkline :values="series.heapUsed || []" color="success" />
              </div>
            </v-card-text>
          </v-card>
        </v-col>

        <!-- 库 -->
        <v-col cols="12" md="6">
          <v-card height="100%" variant="outlined">
            <v-card-text>
              <div class="text-title-medium mb-3">{{ $formatMessage(fork.metrics.library) }}</div>
              <v-row dense>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.books) }}</div>
                  <div class="text-title-large">≈ {{ count(current.books) }}</div>
                </v-col>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.series) }}</div>
                  <div class="text-title-large">≈ {{ count(current.series) }}</div>
                </v-col>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.database) }}</div>
                  <div class="text-title-large">{{ mb(current.dbSize) }}</div>
                </v-col>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.added24h) }}</div>
                  <div class="text-title-large">{{ count(current.booksAdded24h) }}</div>
                </v-col>
              </v-row>
            </v-card-text>
          </v-card>
        </v-col>

        <!-- 下载 -->
        <v-col cols="12" md="6">
          <v-card height="100%" variant="outlined">
            <v-card-text>
              <div class="text-title-medium mb-3">{{ $formatMessage(fork.metrics.downloads) }}</div>
              <v-row dense>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.runningQueued) }}</div>
                  <div class="text-title-large">
                    {{ num(current.dlRunning, 0) }}
                    <span class="text-caption">/ {{ num(current.dlQueued, 0) }}</span>
                  </div>
                </v-col>
                <v-col cols="6">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.failedCancelled) }}</div>
                  <div class="text-title-large">{{ num(current.dlFailed, 0) }}</div>
                </v-col>
                <v-col cols="12">
                  <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.metrics.bytes24h) }}</div>
                  <div class="text-title-large">{{ gb(current.dlBytes24h) }}</div>
                </v-col>
              </v-row>
              <div class="mt-3" style="height: 28px">
                <ServerMetricsSparkline :values="series.dlQueued || []" color="secondary" />
              </div>
            </v-card-text>
          </v-card>
        </v-col>
      </v-row>

      <div class="text-caption text-medium-emphasis">
        {{ sampledText }} · {{ $formatMessage(fork.metrics.footer) }}
      </div>
    </template>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import ServerMetricsSparkline from '@/components/server/MetricsSparkline.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import StatusStrip from '@/components/common/StatusStrip.vue'
import { useIntl } from 'vue-intl'
import { usePolling } from '@/composables/usePolling'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import { apiJson } from '@/functions/api'

interface MetricsPayload {
  sampledAt: number | null
  current: Record<string, number>
  series: Record<string, number[]>
}

const intl = useIntl()

const data = ref<MetricsPayload | null>(null)
const error = ref(false)
const stale = ref(false)
const lastSuccessAt = ref<number | null>(null)

const staleMessage = computed(
  () =>
    intl.formatMessage(fork.metrics.stale) +
    (lastSuccessAt.value
      ? intl.formatMessage(fork.metrics.lastSuccess, {
          time: new Date(lastSuccessAt.value).toLocaleTimeString(),
        })
      : ''),
)

const current = computed(() => data.value?.current || {})
const series = computed(() => data.value?.series || {})

const alerts = computed(() => {
  const out: { level: 'error' | 'warning'; text: string }[] = []
  const c = current.value
  if (c.diskFree !== undefined && c.diskTotal) {
    const ratio = c.diskFree / c.diskTotal
    if (ratio < 0.1)
      out.push({
        level: 'error',
        text: intl.formatMessage(fork.metrics.diskLow, { pct: (ratio * 100).toFixed(1) }),
      })
  }
  if (c.heapUsed !== undefined && c.heapMax) {
    const ratio = c.heapUsed / c.heapMax
    if (ratio > 0.9)
      out.push({
        level: 'warning',
        text: intl.formatMessage(fork.metrics.heapHigh, { pct: (ratio * 100).toFixed(0) }),
      })
  }
  const failed = c.dlFailed24h || 0
  const done = c.dlDone24h || 0
  if (failed + done > 10 && failed / (failed + done) > 0.2) {
    out.push({
      level: 'warning',
      text: intl.formatMessage(fork.metrics.downloadFailRate, {
        pct: ((failed / (failed + done)) * 100).toFixed(0),
        failed,
        done,
      }),
    })
  }
  if (data.value?.sampledAt && Date.now() - data.value.sampledAt > 60_000) {
    out.push({ level: 'warning', text: intl.formatMessage(fork.metrics.sampleStalled) })
  }
  return out
})

const diskLow = computed(() => {
  const free = current.value.diskFree
  const total = current.value.diskTotal
  return !!free && !!total && free / total < 0.1
})

const uptime = computed(() => {
  const s = current.value.uptime
  if (!s) return '—'
  const d = Math.floor(s / 86400)
  const h = Math.floor((s % 86400) / 3600)
  const m = Math.floor((s % 3600) / 60)
  if (d) return `${d}d ${h}h`
  if (h) return `${h}h ${m}m`
  return `${m}m`
})

const sampledText = computed(() => {
  if (!data.value?.sampledAt) return intl.formatMessage(fork.metrics.sampling)
  return intl.formatMessage(fork.metrics.sampledAt, {
    time: new Date(data.value.sampledAt).toLocaleTimeString(),
  })
})

function num(v: number | undefined, digits = 0) {
  if (v === undefined || v === null) return '—'
  return v.toLocaleString(undefined, { maximumFractionDigits: digits, minimumFractionDigits: digits })
}
function pct(v: number | undefined) {
  return v === undefined ? '—' : `${v.toFixed(1)}%`
}
function mb(v: number | undefined) {
  return v === undefined ? '—' : `${v.toFixed(0)} MB`
}
function gb(v: number | undefined) {
  if (v === undefined) return '—'
  if (v >= 1024) return `${(v / 1024).toFixed(1)} TB`
  return `${v.toFixed(1)} GB`
}
function ms(v: number | undefined) {
  if (v === undefined) return '—'
  return v >= 1000 ? `${(v / 1000).toFixed(1)}s` : `${v.toFixed(0)}ms`
}
function count(v: number | undefined) {
  return v === undefined ? '—' : Math.round(v).toLocaleString()
}

async function load() {
  try {
    const next = await apiJson<MetricsPayload>('/api/v1/server/metrics')
    // 后端 15s 才 sample 一次；sampledAt 没变说明是同一份快照，不赋值、不触发图表重算
    if (!data.value || data.value.sampledAt !== next.sampledAt) data.value = next
    error.value = false
    stale.value = false
    lastSuccessAt.value = Date.now()
  } catch {
    // 已有数据时保留旧值，只标记 stale；首次失败才显示错误页
    if (data.value) stale.value = true
    else error.value = true
  }
}

// 后端 ServerMetricsService 每 15s 才 sample 一次；5s 轮询拿到的是同一份 ~50KB 快照
usePolling(load, { interval: 15000 })
</script>
