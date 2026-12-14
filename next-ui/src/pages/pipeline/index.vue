<template>
  <v-container class="pa-4 d-flex flex-column ga-4">
    <div class="d-flex flex-wrap align-center ga-3">
      <div class="text-title-large">流水线总览</div>
      <v-spacer />
      <v-btn
        variant="tonal"
        size="small"
        prepend-icon="i-mdi:refresh"
        :loading="loading"
        @click="load"
      >
        刷新
      </v-btn>
    </div>

    <StatusStrip
      :state="stripState"
      :message="stripMessage"
      :retry="load"
    />

    <SkeletonGrid
      v-if="!summary && !error && loading"
      :count="6"
      :cols="4"
    />

    <v-row
      v-else
      dense
    >
      <v-col
        v-for="stage in stages"
        :key="stage.key"
        cols="12"
        sm="6"
        md="4"
      >
        <v-card
          class="pa-4 h-100 d-flex flex-column ga-1"
          variant="tonal"
        >
          <div class="d-flex align-center ga-2">
            <v-icon :icon="stage.icon" />
            <div class="text-title-small">{{ stage.title }}</div>
            <v-spacer />
            <v-chip
              size="small"
              :color="stage.color"
            >
              {{ stage.badge }}
            </v-chip>
          </div>
          <div class="text-headline-small">{{ stage.headline }}</div>
          <div class="text-body-small text-medium-emphasis">{{ stage.detail }}</div>
        </v-card>
      </v-col>
    </v-row>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { apiJson } from '@/functions/api'
import { usePolling } from '@/composables/usePolling'
import { useDownloadQueue } from '@/composables/download'
import StatusStrip from '@/components/common/StatusStrip.vue'
import SkeletonGrid from '@/components/common/SkeletonGrid.vue'

interface Summary {
  media?: Record<string, number> | null
  coverTasks?: Record<string, number> | null
  tagTasks?: Record<string, number> | null
  coverKeys?: number | null
  archiveFiles?: number | null
}

const summary = ref<Summary | null>(null)
const loading = ref(false)
const error = ref(false)
const stale = ref(false)
const lastOk = ref<number | null>(null)

const { queueStats, uploadStatus, integrityStatus } = useDownloadQueue()

async function load() {
  loading.value = true
  try {
    summary.value = await apiJson<Summary>('/api/v1/pipeline/summary')
    error.value = false
    stale.value = false
    lastOk.value = Date.now()
  } catch {
    if (summary.value) stale.value = true
    else error.value = true
  } finally {
    loading.value = false
  }
}

usePolling(load, { interval: 10000, hiddenInterval: 60000 })

const stripState = computed(() => {
  if (error.value) return 'error'
  if (stale.value) return 'stale'
  if (loading.value && !summary.value) return 'loading'
  return 'idle'
})
const stripMessage = computed(() =>
  error.value
    ? '流水线汇总加载失败'
    : stale.value
      ? '数据可能已过期（显示的是上次成功结果）'
      : '',
)

const stages = computed(() => {
  const s = summary.value ?? {}
  const media = s.media ?? {}
  const cover = s.coverTasks ?? {}
  const tag = s.tagTasks ?? {}
  const q = queueStats.value
  const uploadPending = uploadStatus.value?.pending?.length ?? 0
  return [
    {
      key: 'download',
      title: '发现 / 下载',
      icon: 'i-mdi:download',
      headline: `${q?.running ?? 0} 运行 · ${q?.queued ?? 0} 排队`,
      detail: `失败 ${q?.failed ?? 0} · 完成 ${q?.done ?? 0}`,
      badge: q?.queued ? '运行中' : '空闲',
      color: q?.failed ? 'warning' : 'primary',
    },
    {
      key: 'upload',
      title: '上传',
      icon: 'i-mdi:cloud-upload',
      headline: `${uploadPending} 待上传`,
      detail: `完整性缺失 ${integrityStatus.value?.missingCount ?? 0} · 损坏 ${integrityStatus.value?.corruptCount ?? 0}`,
      badge: uploadPending ? '进行中' : '空闲',
      color: uploadPending ? 'primary' : undefined,
    },
    {
      key: 'archive',
      title: '归档（comic_meta）',
      icon: 'i-mdi:archive',
      headline: `${(s.archiveFiles ?? 0).toLocaleString()} 条归档文件`,
      detail: `封面已有 key：${(s.coverKeys ?? 0).toLocaleString()}`,
      badge: '只读',
      color: undefined,
    },
    {
      key: 'analysis',
      title: '分析',
      icon: 'i-mdi:chart-donut',
      headline: `${(media.ready ?? 0).toLocaleString()} READY`,
      detail: `UNKNOWN ${(media.unknown ?? 0).toLocaleString()} · ERROR ${(media.error ?? 0).toLocaleString()}`,
      badge: (media.unknown ?? 0) > 0 ? '待补' : '完成',
      color: (media.unknown ?? 0) > 0 ? 'warning' : 'success',
    },
    {
      key: 'cover',
      title: '封面',
      icon: 'i-mdi:image',
      headline: `${(cover.done ?? 0).toLocaleString()} 完成`,
      detail: `待处理 ${(cover.new ?? 0).toLocaleString()} · 失败 ${(cover.failed ?? 0).toLocaleString()} · 处理中 ${(cover.claimed ?? 0).toLocaleString()}`,
      badge: (cover.new ?? 0) > 0 ? '进行中' : '完成',
      color: (cover.failed ?? 0) > 0 ? 'warning' : 'success',
    },
    {
      key: 'tag',
      title: '标签',
      icon: 'i-mdi:tag',
      headline: `${(tag.done ?? 0).toLocaleString()} 完成`,
      detail: `待处理 ${(tag.new ?? 0).toLocaleString()} · 失败 ${(tag.failed ?? 0).toLocaleString()}`,
      badge: (tag.new ?? 0) > 0 ? '待处理' : '完成',
      color: (tag.failed ?? 0) > 0 ? 'warning' : 'success',
    },
  ]
})
</script>
