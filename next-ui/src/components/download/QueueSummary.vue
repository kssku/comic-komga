<template>
  <div class="queue-summary">
    <template v-if="!initialLoaded">
      <v-card class="mb-2 queue-skeleton-card" height="84" aria-hidden="true">
        <v-skeleton-loader type="list-item-three-line" />
      </v-card>
      <v-card class="mb-2 queue-skeleton-card" height="32" aria-hidden="true">
        <v-skeleton-loader type="list-item" />
      </v-card>
      <v-card class="mb-2 queue-skeleton-card" height="48" aria-hidden="true">
        <v-skeleton-loader type="list-item-two-line" />
      </v-card>
      <v-card class="mb-2 queue-skeleton-card" height="64" aria-hidden="true">
        <v-skeleton-loader type="list-item-three-line" />
      </v-card>
      <v-card class="queue-skeleton-card" height="32" aria-hidden="true">
        <v-skeleton-loader type="list-item" />
      </v-card>
    </template>

    <template v-else>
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
                @click.stop="cancel(job)"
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
            v-if="kind !== 'login_required' && kind !== 'not_found' && kind !== 'no_images'"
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
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useIntl } from 'vue-intl'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import { useDownloadQueue, type Job } from '@/composables/download'

const emit = defineEmits<{
  (e: 'detail', job: Job): void
  (e: 'cancel', job: Job): void
}>()

const intl = useIntl()
const { jobs, speeds, byteSpeeds, stale, lastSuccessAt, initialLoaded, uploadStatus, queueStats, integrityStatus, retryByKind } =
  useDownloadQueue()

const runningJobs = computed(() => jobs.value.filter((j) => j.state === 'Running'))
const sortedFailKinds = computed(() =>
  Object.entries(queueStats.value?.byErrorKind ?? {}).sort((a, b) => b[1] - a[1]),
)
const pendingUploads = computed(() => uploadStatus.value.counts.uploading ?? 0)
const stuckUploads = computed(() => uploadStatus.value.counts.stuck ?? 0)
const failedUploads = computed(() => uploadStatus.value.counts.failed ?? 0)

function kindLabel(kind: string) {
  const map: Record<string, any> = {
    login_required: fork.download.errLoginRequired,
    rate_limit: fork.download.errRateLimit,
    not_found: fork.download.errNotFound,
    network: fork.download.errNetwork,
    timeout: fork.download.errTimeout,
    ssl: fork.download.errSsl,
    no_images: fork.download.errNoImages,
    source_error: fork.download.errSource,
    storage: fork.download.errStorage,
    db: fork.download.errDb,
    legacy: fork.download.errLegacy,
    unknown: fork.download.errUnknown,
  }
  return intl.formatMessage(map[kind] ?? fork.download.errUnknown)
}

function kindColor(kind: string) {
  if (['network', 'timeout', 'ssl', 'rate_limit', 'source_error', 'storage', 'db'].includes(kind)) return 'warning'
  if (kind === 'unknown' || kind === 'legacy') return 'secondary'
  return 'error'
}

function pct(n: number | undefined, total: number | undefined) {
  if (!total) return '0%'
  return `${Math.min(100, Math.round(((n ?? 0) / total) * 100))}%`
}

function speedText(job: Job) {
  const s = speeds.value[job.id] ?? 0
  const b = byteSpeeds.value[job.id] ?? 0
  const parts: string[] = []
  if (s > 0) {
    // series 任务的 done_pages 记的是章节数，不是页数
    parts.push(
      intl.formatMessage(job.kind === 'series' ? fork.download.speedChapters : fork.download.speedPages, {
        n: s.toFixed(1),
      }),
    )
  }
  if (b > 0) parts.push(intl.formatMessage(fork.download.speedBytes, { n: (b / 1048576).toFixed(2) }))
  return parts.length ? parts.join(' · ') : intl.formatMessage(fork.download.speedPending)
}

function etaText(job: Job) {
  const s = speeds.value[job.id] ?? 0
  const b = byteSpeeds.value[job.id] ?? 0
  const done = job.donePages ?? 0
  const left = (job.pages ?? 0) - done - (job.failedPages ?? 0)
  if (left <= 0) return intl.formatMessage(fork.download.packing)
  // 有字节速度 + 已完成单元数 → 用已下字节估算剩余
  if (b > 0 && done > 0 && (job.bytes ?? 0) > 0) {
    const sec = Math.round((((job.bytes ?? 0) / done) * left) / b)
    return intl.formatMessage(fork.download.eta, { n: sec })
  }
  if (s <= 0) return '—'
  const sec = Math.round(left / s)
  return intl.formatMessage(fork.download.eta, { n: sec })
}

function openDetail(job: Job) {
  emit('detail', job)
}

function cancel(job: Job) {
  emit('cancel', job)
}
</script>

<style scoped>
.queue-summary {
  min-height: 296px;
}
.queue-skeleton-card {
  overflow: hidden;
}
.queue-skeleton-card :deep(.v-skeleton-loader) {
  height: 100%;
  padding: 8px 12px;
}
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
</style>
