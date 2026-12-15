<template>
  <v-menu location="bottom end">
    <template #activator="{ props }">
      <v-chip
        v-bind="props"
        aria-label="流水线状态"
        size="small"
        variant="tonal"
        class="text-none"
        :color="errorCount > 0 ? 'error' : 'primary'"
      >
        <template #prepend>
          <v-icon icon="i-mdi:pipe" size="16" />
        </template>
        流水线{{ active > 0 ? ` · ${active}` : '' }}
      </v-chip>
    </template>
    <v-card
      min-width="280"
      class="pa-3 d-flex flex-column ga-2"
    >
      <div class="text-title-small">下载队列</div>
      <div class="d-flex ga-4 text-body-small">
        <span>运行 {{ queueStats?.running ?? 0 }}</span>
        <span>排队 {{ queueStats?.queued ?? 0 }}</span>
        <span>失败 {{ queueStats?.failed ?? 0 }}</span>
      </div>
      <div class="text-body-small text-medium-emphasis">
        上传待处理 {{ uploadPending }} · 完整性缺失 {{ integrityStatus?.missingCount ?? 0 }}
      </div>
      <v-divider />
      <v-list
        density="compact"
        class="py-0"
      >
        <v-list-item
          to="/pipeline"
          prepend-icon="i-mdi:pipe"
          title="流水线总览"
          density="compact"
        />
        <v-list-item
          to="/download/queue"
          prepend-icon="i-mdi:download"
          title="下载队列"
          density="compact"
        />
      </v-list>
    </v-card>
  </v-menu>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useDownloadQueue } from '@/composables/download'

const { queueStats, uploadStatus, integrityStatus } = useDownloadQueue()
const active = computed(() => (queueStats.value?.running ?? 0) + (queueStats.value?.queued ?? 0))
const errorCount = computed(() => queueStats.value?.failed ?? 0)
const uploadPending = computed(() => uploadStatus.value?.pending?.length ?? 0)
</script>
