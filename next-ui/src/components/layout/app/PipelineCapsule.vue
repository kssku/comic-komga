<template>
  <v-menu location="bottom end">
    <template #activator="{ props }">
      <v-chip
        v-bind="props"
        aria-label="流水线状态"
        size="small"
        variant="tonal"
        class="text-none"
        :color="chipColor"
      >
        <template #prepend>
          <v-icon icon="i-mdi:pipe" size="16" />
        </template>
        流水线{{ active > 0 ? ` · ${active}` : '' }}{{ q.paused ? '（暂停）' : '' }}
      </v-chip>
    </template>
    <v-card
      min-width="340"
      max-width="420"
      class="pa-3 d-flex flex-column ga-2"
    >
      <div class="d-flex align-center ga-2">
        <div class="text-title-small">流水线总览</div>
        <v-spacer />
        <span v-if="lastSuccessAt" class="text-caption text-medium-emphasis">
          {{ new Date(lastSuccessAt).toLocaleTimeString() }} 更新
        </span>
      </div>
      <div v-if="error" class="text-body-small text-error">状态加载失败</div>
      <div v-else-if="stale" class="text-body-small text-warning">显示的是上次成功数据</div>

      <div class="text-body-small">
        <b>下载</b>：运行 {{ q.running ?? 0 }} · 排队 {{ q.queued ?? 0 }} · 失败 {{ q.failed ?? 0 }}
        <span v-if="q.paused" class="text-warning"> · 已暂停</span>
      </div>
      <div class="text-body-small">
        <b>上传</b>：待上传 {{ uploadPending }}
        <span v-if="uploadAgeText" class="text-medium-emphasis"> · 状态 {{ uploadAgeText }}</span>
        <span v-if="uploadSuspicious" class="text-warning"> · 可能已停</span>
      </div>
      <div class="text-body-small">
        <b>分析</b>：已分析 {{ media.ready ?? 0 }} · 待分析 {{ media.unknown ?? 0 }} · 失败 {{ media.error ?? 0 }}
        <span v-if="analyzeTasks > 0" class="text-primary"> · 任务 {{ analyzeTasks }}</span>
      </div>
      <div class="text-body-small">
        <b>封面</b>：完成 {{ cover.done ?? 0 }} · 失败 {{ cover.failed ?? 0 }} · 待处理 {{ cover.new ?? 0 }}
      </div>
      <div class="text-body-small">
        <b>标签</b>：完成 {{ tag.done ?? 0 }} · 失败 {{ tag.failed ?? 0 }} · 无标签 {{ tag.notag ?? 0 }}
      </div>
      <div class="text-body-small">
        <b>归档</b>：{{ (summary?.archiveFiles ?? 0).toLocaleString() }} 条
        <span v-if="migrationTotal > 0"> · <b>迁移</b> 剩 {{ migrationTotal.toLocaleString() }}</span>
      </div>
      <template v-if="taskEntries.length">
        <v-divider />
        <div class="text-body-small text-medium-emphasis">内部任务队列</div>
        <div v-for="[type, count] in taskEntries" :key="type" class="text-body-small">
          {{ taskLabel(type) }}: {{ count }}
        </div>
      </template>
      <v-divider />
      <div class="d-flex flex-wrap ga-2">
        <v-btn size="small" variant="tonal" to="/pipeline">流水线总览</v-btn>
        <v-btn size="small" variant="text" to="/download/queue">下载队列</v-btn>
        <v-btn size="small" variant="text" to="/media/analysis">媒体分析</v-btn>
        <v-btn size="small" variant="text" to="/download/settings">运行参数</v-btn>
      </div>
    </v-card>
  </v-menu>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { usePipelineSummary } from '@/composables/pipeline'
import { taskNameMessage } from '@/utils/i18n/enum/task'

const { summary, error, stale, lastSuccessAt } = usePipelineSummary()
const q = computed<Record<string, any>>(() => summary.value?.queue ?? {})
const media = computed(() => summary.value?.media ?? {})
const cover = computed(() => summary.value?.coverTasks ?? {})
const tag = computed(() => summary.value?.tagTasks ?? {})
const active = computed(() => (q.value.running ?? 0) + (q.value.queued ?? 0))
const uploadPending = computed(() => summary.value?.upload?.pendingCount ?? summary.value?.upload?.pending?.length ?? 0)
const uploadAge = computed(() => {
  const ts = summary.value?.upload?.updatedAt
  return ts ? Math.max(0, Math.floor(Date.now() / 1000 - ts)) : null
})
const uploadAgeText = computed(() => {
  const s = uploadAge.value
  if (s === null) return ''
  if (s < 60) return '刚刚'
  if (s < 3600) return `${Math.floor(s / 60)} 分钟前`
  return `${Math.floor(s / 3600)} 小时前`
})
const uploadSuspicious = computed(() => uploadPending.value > 0 && (uploadAge.value ?? 0) > 600)
const analyzeTasks = computed(() => summary.value?.tasks?.AnalyzeBook ?? 0)
const migrationTotal = computed(() => Object.values(summary.value?.migration ?? {}).reduce((a, b) => a + b, 0))
const taskEntries = computed(() => Object.entries(summary.value?.tasks ?? {}).filter(([, n]) => n > 0))
const chipColor = computed(() => {
  if (error.value) return 'error'
  if (stale.value || q.value.failed > 0 || uploadSuspicious.value) return 'warning'
  if (active.value > 0 || uploadPending.value > 0) return 'primary'
  return 'primary'
})
function taskLabel(type: string) {
  const m = taskNameMessage[type]
  return m ? String(m.defaultMessage ?? type) : type
}
</script>
