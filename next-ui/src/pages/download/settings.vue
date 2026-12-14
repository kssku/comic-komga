<template>
  <v-container fluid class="pa-0 pa-sm-4">
    <v-card max-width="820px">
      <v-card-text>
        <div class="d-flex align-center mb-4">
          <div class="text-label-large">{{ $formatMessage(fork.download.concurrency) }}</div>
          <v-spacer />
          <v-chip v-if="dirty" size="small" color="warning" variant="flat" class="mr-2">
            {{ $formatMessage(fork.download.pendingApply) }}
          </v-chip>
          <v-chip v-else-if="effectiveImages !== null" size="small" variant="tonal">
            {{ $formatMessage(fork.download.effectiveNow, { images: effectiveImages, workers: effectiveWorkers }) }}
          </v-chip>
        </div>

        <div class="d-flex align-center ga-4 mb-6">
          <div class="flex-grow-1">
            <div class="text-body-2">{{ $formatMessage(fork.download.imageConcurrency) }}</div>
            <div class="text-caption text-medium-emphasis">
              {{ $formatMessage(fork.download.imageConcurrencyHint) }}
            </div>
          </div>
          <v-slider
            v-model="images"
            :min="1"
            :max="64"
            step="1"
            color="primary"
            hide-details
            class="flex-grow-0"
            style="width: 260px"
            @end="applyNow"
          />
          <v-chip size="small" variant="tonal" class="justify-center" style="width: 48px">
            {{ images }}
          </v-chip>
        </div>

        <div class="d-flex align-center ga-4 mb-6">
          <div class="flex-grow-1">
            <div class="text-body-2">{{ $formatMessage(fork.download.taskConcurrency) }}</div>
            <div class="text-caption text-medium-emphasis">
              {{ $formatMessage(fork.download.taskConcurrencyHint) }}
            </div>
          </div>
          <v-slider
            v-model="workers"
            :min="1"
            :max="maxWorkers"
            step="1"
            color="primary"
            hide-details
            class="flex-grow-0"
            style="width: 260px"
            @end="applyNow"
          />
          <v-chip size="small" variant="tonal" class="justify-center" style="width: 48px">
            {{ workers }}
          </v-chip>
        </div>

        <v-divider class="mb-4" />

        <div class="d-flex align-center">
          <span class="text-caption text-medium-emphasis">
            {{ $formatMessage(fork.download.hotReloadHint) }}
          </span>
          <v-spacer />
          <v-btn
            variant="text"
            size="small"
            :disabled="!dirty"
            :loading="applying"
            @click="applyNow"
          >
            {{ $formatMessage(fork.download.applyNow) }}
          </v-btn>
          <v-btn variant="text" size="small" color="warning" @click="confirmReset = true">
            {{ $formatMessage(fork.download.restoreDefault) }}
          </v-btn>
        </div>
      </v-card-text>
    </v-card>

    <v-card max-width="820px" class="mt-4">
      <v-card-text>
        <div class="d-flex align-center mb-4">
          <div class="text-label-large">{{ $formatMessage(fork.download.cd2Title) }}</div>
          <v-spacer />
          <v-chip size="small" :color="cd2Reachable ? 'success' : 'error'" variant="tonal">
            {{ cd2Reachable ? $formatMessage(fork.download.cd2Online) : $formatMessage(fork.download.cd2Offline) }}
          </v-chip>
        </div>

        <div class="d-flex align-center ga-4 mb-4">
          <div class="flex-grow-1">
            <div class="text-body-2">{{ $formatMessage(fork.download.cd2Threads) }}</div>
            <div class="text-caption text-medium-emphasis">
              {{ $formatMessage(fork.download.cd2ThreadsHint, { n: savedThreads ?? '—' }) }}
            </div>
          </div>
          <v-slider
            v-model="threads"
            :min="1"
            :max="8"
            step="1"
            color="primary"
            hide-details
            :disabled="!cd2Reachable"
            class="flex-grow-0"
            style="width: 260px"
            @end="saveThreads"
          />
          <v-chip size="small" variant="tonal" class="justify-center" style="width: 48px">
            {{ threads }}
          </v-chip>
        </div>

        <v-divider class="mb-3" />

        <div v-if="cd2Files.length" class="mb-3">
          <div
            v-for="f in cd2Files.slice(0, 5)"
            :key="f.key"
            class="mb-2"
          >
            <div class="d-flex align-center text-caption">
              <span class="text-truncate" style="max-width: 70%">{{ baseName(f.key) }}</span>
              <v-spacer />
              <span class="text-medium-emphasis">
                {{ sizeText(f.transferred) }} / {{ sizeText(f.size) }}
                <span v-if="f.status"> · {{ f.status }}</span>
              </span>
            </div>
            <v-progress-linear
              :model-value="f.size ? Math.round((f.transferred / f.size) * 100) : 0"
              height="4"
              rounded
              :color="f.error ? 'error' : 'primary'"
              class="mt-1"
            />
            <div v-if="f.error" class="text-caption text-error">{{ f.error }}</div>
          </div>
          <div v-if="cd2Files.length > 5" class="text-caption text-medium-emphasis">
            {{ $formatMessage(fork.download.cd2MoreFiles, { n: cd2Files.length - 5 }) }}
          </div>
        </div>

        <div class="d-flex align-center">
          <span class="text-caption text-medium-emphasis">
            {{ $formatMessage(fork.download.cd2Queue, { n: cd2Count, speed: speedText }) }}
          </span>
          <v-spacer />
          <v-btn
            size="small"
            variant="text"
            :loading="cd2Busy"
            :disabled="!cd2Reachable"
            @click="pauseUploads"
          >
            {{ $formatMessage(fork.download.cd2Pause) }}
          </v-btn>
          <v-btn
            size="small"
            variant="text"
            :loading="cd2Busy"
            :disabled="!cd2Reachable"
            @click="resumeUploads"
          >
            {{ $formatMessage(fork.download.cd2Resume) }}
          </v-btn>
        </div>
      </v-card-text>
    </v-card>

    <!-- 恢复默认：会立刻改变正在跑的下载并发，先确认 -->
    <v-dialog v-model="confirmReset" max-width="420">
      <v-card>
        <v-card-title class="text-body-large">{{ $formatMessage(fork.download.restoreDefault) }}</v-card-title>
        <v-card-text class="text-body-2">
          {{ $formatMessage(fork.download.restoreConfirm, { images: defaultImages ?? 12, workers: defaultWorkers ?? 3 }) }}
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <v-btn variant="text" @click="confirmReset = false">
            {{ $formatMessage(fork.download.cancel) }}
          </v-btn>
          <v-btn color="warning" variant="flat" @click="doReset">
            {{ $formatMessage(fork.download.confirm) }}
          </v-btn>
        </v-card-actions>
      </v-card>
    </v-dialog>

    <v-snackbar v-model="snackbar" :timeout="2500">{{ snackbarText }}</v-snackbar>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useIntl } from 'vue-intl'
import { useDownloadTuning, apiJson, DOWNLOAD_API } from '@/composables/download'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import { usePolling } from '@/composables/usePolling'

const intl = useIntl()

const {
  images,
  workers,
  maxWorkers,
  effectiveImages,
  effectiveWorkers,
  defaultImages,
  defaultWorkers,
  load,
  apply,
  reset,
} = useDownloadTuning()

const snackbar = ref(false)
const snackbarText = ref('')
const applying = ref(false)
const confirmReset = ref(false)

// 滑块和服务端生效值不一致 = 改了没应用
const dirty = computed(
  () =>
    effectiveImages.value !== null &&
    (images.value !== effectiveImages.value || workers.value !== effectiveWorkers.value),
)

// CD2 上传控制
const threads = ref(4)
const savedThreads = ref<number | null>(null)
const cd2Count = ref(0)
const cd2Speed = ref(0)
const cd2Files = ref<Array<{ key: string; size: number; transferred: number; status: string; error?: string | null }>>([])
const cd2Busy = ref(false)
const cd2Reachable = ref(false)
const speedText = computed(() =>
  cd2Speed.value > 0 ? `${(cd2Speed.value / 1048576).toFixed(1)} MB/s` : '—',
)

let cd2Init = false
async function loadCd2() {
  // 两个接口并行拿；配置只在首次同步进输入框，避免轮询把用户正在改的线程数冲掉
  const [cfgR, upR] = await Promise.allSettled([
    apiJson<{ maxUploadThreads: number | null }>(`${DOWNLOAD_API}/cd2/config`),
    apiJson<{
      totalCount: number
      bytesPerSecond?: number
      files?: typeof cd2Files.value
    }>(`${DOWNLOAD_API}/cd2/uploads`),
  ])
  if (cfgR.status === 'fulfilled') {
    const cfg = cfgR.value
    savedThreads.value = cfg.maxUploadThreads
    if (!cd2Init) {
      threads.value = cfg.maxUploadThreads ?? 4
      cd2Init = true
    }
    cd2Reachable.value = true
  } else {
    cd2Reachable.value = false
  }
  if (upR.status === 'fulfilled') {
    const up = upR.value
    cd2Count.value = up.totalCount
    cd2Speed.value = up.bytesPerSecond ?? 0
    cd2Files.value = up.files ?? []
  }
}

async function saveThreads() {
  cd2Busy.value = true
  try {
    const cfg = await apiJson<{ maxUploadThreads: number | null }>(
      `${DOWNLOAD_API}/cd2/config?uploadThreads=${threads.value}`,
      { method: 'POST' },
    )
    savedThreads.value = cfg.maxUploadThreads
    toast(intl.formatMessage(fork.download.cd2Saved, { n: cfg.maxUploadThreads ?? threads.value }))
  } catch {
    toast(intl.formatMessage(fork.download.cd2SaveFailed))
  } finally {
    cd2Busy.value = false
  }
}

async function pauseUploads() {
  cd2Busy.value = true
  try {
    await apiJson(`${DOWNLOAD_API}/cd2/uploads/pause`, { method: 'POST' })
    toast(intl.formatMessage(fork.download.cd2Paused))
  } catch {
    toast(intl.formatMessage(fork.download.cd2SaveFailed))
  } finally {
    cd2Busy.value = false
  }
}

async function resumeUploads() {
  cd2Busy.value = true
  try {
    await apiJson(`${DOWNLOAD_API}/cd2/uploads/resume`, { method: 'POST' })
    toast(intl.formatMessage(fork.download.cd2Resumed))
  } catch {
    toast(intl.formatMessage(fork.download.cd2SaveFailed))
  } finally {
    cd2Busy.value = false
  }
}

function baseName(key: string) {
  return key.split(/[\\/]/).pop() || key
}

function sizeText(bytes: number) {
  if (!bytes) return '0'
  if (bytes >= 1073741824) return (bytes / 1073741824).toFixed(2) + ' GB'
  return (bytes / 1048576).toFixed(1) + ' MB'
}

function toast(text: string) {
  snackbarText.value = text
  snackbar.value = true
}

async function applyNow() {
  if (applying.value) return
  applying.value = true
  try {
    const d = await apply()
    toast(
      intl.formatMessage(fork.download.applied, {
        images: d?.images ?? images.value,
        workers: d?.workers ?? workers.value,
      }),
    )
  } catch {
    toast(intl.formatMessage(fork.download.applyFailed))
  } finally {
    applying.value = false
  }
}

async function doReset() {
  confirmReset.value = false
  try {
    await reset()
    toast(intl.formatMessage(fork.download.restored))
  } catch {
    toast(intl.formatMessage(fork.download.restoreFailed))
  }
}

load()
// CD2 状态：有在传的文件时 5s 刷一次，空闲 15s；页面隐藏再降到 60s（usePolling 管可见性 + 防叠加）
usePolling(loadCd2, {
  interval: () => (cd2Files.value.length > 0 ? 5000 : 15000),
  hiddenInterval: 60000,
})
</script>
