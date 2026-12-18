<template>
  <PageFrame width="standard">
    <PageHeader
      eyebrow="TASKS / DOWNLOAD SETTINGS"
      :title="$formatMessage(fork.download.settingsTitle)"
      :subtitle="$formatMessage(fork.download.settingsSubtitle)"
      icon="i-mdi:tune"
    />

    <v-card max-width="820px" variant="outlined">
      <v-card-text>
        <div class="d-flex align-center mb-4">
          <div class="text-title-medium">{{ $formatMessage(fork.download.concurrency) }}</div>
          <v-spacer />
          <StatusChip
            v-if="dirty"
            tone="warning"
            :label="$formatMessage(fork.download.pendingApply)"
          />
          <StatusChip
            v-else-if="effectiveImages !== null"
            tone="info"
            :label="$formatMessage(fork.download.effectiveNow, { images: effectiveImages, workers: effectiveWorkers })"
          />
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
          <AppButton
            variant="text"
            :disabled="!dirty"
            :loading="applying"
            @click="applyNow"
          >
            {{ $formatMessage(fork.download.applyNow) }}
          </AppButton>
          <AppButton variant="warning" @click="confirmReset = true">
            {{ $formatMessage(fork.download.restoreDefault) }}
          </AppButton>
        </div>
      </v-card-text>
    </v-card>

    <Cd2UploadCard />

    <!-- 恢复默认：会立刻改变正在跑的下载并发，先确认 -->
    <v-dialog v-model="confirmReset" max-width="420">
      <v-card>
        <v-card-title class="text-title-medium">{{ $formatMessage(fork.download.restoreDefault) }}</v-card-title>
        <v-card-text class="text-body-2">
          {{ $formatMessage(fork.download.restoreConfirm, { images: defaultImages ?? 12, workers: defaultWorkers ?? 3 }) }}
        </v-card-text>
        <v-card-actions>
          <v-spacer />
          <AppButton variant="text" @click="confirmReset = false">
            {{ $formatMessage(fork.download.cancel) }}
          </AppButton>
          <AppButton variant="warning" @click="doReset">
            {{ $formatMessage(fork.download.confirm) }}
          </AppButton>
        </v-card-actions>
      </v-card>
    </v-dialog>

    <v-snackbar v-model="snackbar" :timeout="2500">{{ snackbarText }}</v-snackbar>
  </PageFrame>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { useIntl } from 'vue-intl'
import { useDownloadTuning } from '@/composables/download'
import Cd2UploadCard from '@/components/download/Cd2UploadCard.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import PageFrame from '@/components/common/PageFrame.vue'
import StatusChip from '@/components/common/StatusChip.vue'
import AppButton from '@/components/common/AppButton.vue'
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
