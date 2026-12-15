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

    <Cd2UploadCard />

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
import { useDownloadTuning } from '@/composables/download'
import Cd2UploadCard from '@/components/download/Cd2UploadCard.vue'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'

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
</script>
