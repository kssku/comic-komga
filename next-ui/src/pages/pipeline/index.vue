<template>
  <v-container class="pa-4 d-flex flex-column ga-4">
    <PageHeader
      title="流水线总览"
      subtitle="书库内容的获取、加工、归档与迁移状态"
      icon="i-mdi:pipe"
    >
      <span v-if="lastSuccessAt" class="text-caption text-medium-emphasis">
        上次成功 {{ new Date(lastSuccessAt).toLocaleTimeString() }}
      </span>
      <AppButton
        variant="secondary"
        prepend-icon="i-mdi:refresh"
        :loading="loading"
        @click="load"
      >
        刷新
      </AppButton>
    </PageHeader>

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

    <template v-else>
      <section
        v-for="group in stageGroups"
        :key="group.key"
        class="k-section"
      >
        <div class="d-flex flex-wrap align-baseline ga-2">
          <div class="text-title-medium">{{ group.title }}</div>
          <div class="text-caption text-medium-emphasis">{{ group.subtitle }}</div>
        </div>
        <v-row dense>
          <v-col
            v-for="stage in group.stages"
            :key="stage.key"
            cols="12"
            sm="6"
            md="4"
          >
            <StatCard
              :label="stage.title"
              :value="stage.headline"
              :detail="stage.detail"
              :icon="stage.icon"
              :badge="stage.badge"
              :badge-tone="stage.tone"
              :to="stage.to"
            >
              <AppButton
                v-if="stage.retry && stage.retryCount > 0"
                variant="warning"
                :loading="retrying === stage.retry"
                @click.stop="retryFailed(stage.retry)"
              >
                重试失败 {{ stage.retryCount }}
              </AppButton>
            </StatCard>
          </v-col>
        </v-row>
      </section>

      <v-card v-if="(summary?.recentJobs?.length ?? 0) > 0" class="pa-4" variant="outlined">
        <div class="d-flex align-center ga-2 mb-2">
          <v-icon icon="i-mdi:history" />
          <div class="text-title-medium">最近下载任务</div>
        </div>
        <v-table density="compact">
          <thead>
            <tr>
              <th>时间</th>
              <th>标题 / 目标</th>
              <th>源</th>
              <th>状态</th>
              <th>页数</th>
              <th>错误</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="job in summary?.recentJobs ?? []" :key="job.id">
              <td class="text-caption">{{ job.createdAt }}</td>
              <td class="text-caption">{{ job.title || job.targetId }}</td>
              <td class="text-caption">{{ job.source }}</td>
              <td class="text-caption">{{ job.state }}</td>
              <td class="text-caption">{{ job.donePages }}/{{ job.pages }}</td>
              <td class="text-caption">{{ job.errorKind || job.message }}</td>
            </tr>
          </tbody>
        </v-table>
      </v-card>

      <v-card class="pa-4" variant="outlined">
        <div class="d-flex align-center ga-2 mb-2">
          <v-icon icon="i-mdi:format-list-checks" />
          <div class="text-title-medium">内部任务队列（Komga）</div>
        </div>
        <div v-if="taskEntries.length" class="d-flex flex-wrap ga-3">
          <v-chip v-for="[type, count] in taskEntries" :key="type" size="small" variant="tonal">
            {{ taskLabel(type) }} · {{ count }}
          </v-chip>
        </div>
        <div v-else class="text-body-small text-medium-emphasis">当前没有运行中的内部任务</div>
      </v-card>
    </template>

    <v-snackbar v-model="snackbar" :timeout="3000">{{ snackbarText }}</v-snackbar>
  </v-container>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { usePipelineSummary } from '@/composables/pipeline'
import { usePolling } from '@/composables/usePolling'
import StatusStrip from '@/components/common/StatusStrip.vue'
import SkeletonGrid from '@/components/common/SkeletonGrid.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import StatCard from '@/components/common/StatCard.vue'
import AppButton from '@/components/common/AppButton.vue'
import { taskNameMessage } from '@/utils/i18n/enum/task'
import { apiJson } from '@/functions/api'
import type { StatusTone } from '@/functions/status'

const { summary, loading, error, stale, lastSuccessAt, load } = usePipelineSummary()
const retrying = ref('')
const snackbar = ref(false)
const snackbarText = ref('')

async function retryFailed(kind: string) {
  retrying.value = kind
  try {
    const r = await apiJson<{ requeued: number }>(`/api/v1/pipeline/${kind}/retry-failed`, { method: 'POST' })
    snackbarText.value = `已重新排队 ${r.requeued} 条`
    await load()
  } catch {
    snackbarText.value = '重试提交失败'
  } finally {
    retrying.value = ''
    snackbar.value = true
  }
}
usePolling(load, { interval: 10000, hiddenInterval: 60000, immediate: false })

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

const taskEntries = computed(() =>
  Object.entries(summary.value?.tasks ?? {}).filter(([, n]) => (n ?? 0) > 0),
)
function taskLabel(type: string) {
  const m = taskNameMessage[type]
  return m ? String(m.defaultMessage ?? type) : type
}

const stages = computed(() => {
  const s = summary.value ?? {}
  const media = s.media ?? {}
  const cover = s.coverTasks ?? {}
  const tag = s.tagTasks ?? {}
  const q = (s.queue ?? {}) as Record<string, any>
  const upload = (s.upload ?? {}) as Record<string, any>
  const integrity = (s.integrity ?? {}) as Record<string, any>
  const patrol = (s.integrityPatrol ?? {}) as Record<string, any>
  const migration = (s.migration ?? {}) as Record<string, number>
  const migrationTotal = Object.values(migration).reduce((a, b) => a + b, 0)
  const active = (q.running ?? 0) + (q.queued ?? 0)
  const uploadPending = upload.pendingCount ?? upload.pending?.length ?? 0
  const uploadAge = upload.updatedAt ? Math.max(0, Math.floor(Date.now() / 1000 - upload.updatedAt)) : null
  const uploadSuspicious = uploadPending > 0 && (uploadAge ?? 0) > 600
  const analyzeTasks = s.tasks?.AnalyzeBook ?? 0
  const integrityText = [
    `抽查 ${integrity.checked ?? 0} 本（缺失 ${integrity.missingCount ?? 0} / 损坏 ${integrity.corruptCount ?? 0}）`,
    patrol.at ? `全量巡检 缺文件 ${patrol.booksWithoutFile ?? 0} / 未登记文件 ${patrol.filesWithoutBook ?? 0}` : '',
  ].filter(Boolean).join(' · ')

  return [
    {
      key: 'download',
      title: '发现 / 下载',
      icon: 'i-mdi:download',
      headline: `${q.running ?? 0} 运行 · ${q.queued ?? 0} 排队`,
      detail: `失败 ${q.failed ?? 0} · 完成 ${q.done ?? 0}${q.paused ? ' · 队列已暂停' : ''}`,
      badge: q.paused ? '已暂停' : active > 0 ? '运行中' : '空闲',
      tone: (q.paused ? 'warning' : active > 0 ? 'primary' : q.failed > 0 ? 'warning' : 'success') as StatusTone,
      to: '/download/queue',
    },
    {
      key: 'upload',
      title: '上传',
      icon: 'i-mdi:cloud-upload',
      headline: `${uploadPending} 待上传`,
      detail: `上传中 ${upload.counts?.uploading ?? 0} · 卡住 ${upload.counts?.stuck ?? 0} · 失败 ${upload.counts?.failed ?? 0}${uploadAge !== null ? ` · 状态更新 ${uploadAge}s 前` : ''}${uploadSuspicious ? ' · 可能已停' : ''}`,
      badge: uploadPending ? (uploadSuspicious ? '可能已停' : '进行中') : '空闲',
      tone: (uploadSuspicious ? 'warning' : uploadPending ? 'primary' : 'success') as StatusTone,
      to: '/download/queue',
    },
    {
      key: 'archive',
      title: '归档索引',
      icon: 'i-mdi:archive',
      headline: `${(s.archiveFiles ?? 0).toLocaleString()} 条归档文件`,
      detail: `封面 key ${(s.coverKeys ?? 0).toLocaleString()} · ${integrityText}`,
      badge: '只读',
      tone: 'info' as StatusTone,
    },
    {
      key: 'analysis',
      title: '媒体分析',
      icon: 'i-mdi:chart-donut',
      headline: `${(media.ready ?? 0).toLocaleString()} 就绪`,
      detail: `未分析 ${(media.unknown ?? 0).toLocaleString()} · 错误 ${(media.error ?? 0).toLocaleString()}${analyzeTasks > 0 ? ` · 队列中 ${analyzeTasks}` : ''}`,
      badge: analyzeTasks > 0 ? '分析中' : (media.unknown ?? 0) > 0 ? '待分析' : '完成',
      tone: (analyzeTasks > 0 ? 'primary' : (media.unknown ?? 0) > 0 ? 'warning' : 'success') as StatusTone,
      to: '/media/analysis',
    },
    {
      key: 'cover',
      title: '封面回填',
      icon: 'i-mdi:image',
      headline: `${(cover.done ?? 0).toLocaleString()} 完成`,
      detail: `待处理 ${(cover.new ?? 0).toLocaleString()} · 处理中 ${(cover.claimed ?? 0).toLocaleString()} · 失败 ${(cover.failed ?? 0).toLocaleString()}`,
      badge: (cover.claimed ?? 0) > 0 ? '运行中' : (cover.new ?? 0) > 0 ? '待处理' : (cover.failed ?? 0) > 0 ? '有失败' : '完成',
      tone: ((cover.claimed ?? 0) > 0 ? 'primary' : (cover.failed ?? 0) > 0 ? 'warning' : (cover.new ?? 0) > 0 ? 'warning' : 'success') as StatusTone,
      retry: 'cover',
      retryCount: cover.failed ?? 0,
    },
    {
      key: 'tag',
      title: '标签回填',
      icon: 'i-mdi:tag',
      headline: `${(tag.done ?? 0).toLocaleString()} 完成`,
      detail: `待处理 ${(tag.new ?? 0).toLocaleString()} · 失败 ${(tag.failed ?? 0).toLocaleString()} · 无标签 ${(tag.notag ?? 0).toLocaleString()}`,
      badge: (tag.new ?? 0) > 0 ? '待处理' : (tag.failed ?? 0) > 0 ? '有失败' : '完成',
      tone: ((tag.failed ?? 0) > 0 ? 'warning' : (tag.new ?? 0) > 0 ? 'warning' : 'success') as StatusTone,
      retry: 'tag',
      retryCount: tag.failed ?? 0,
    },
    {
      key: 'migration',
      title: '数据迁移',
      icon: 'i-mdi:folder-move',
      headline: `${migrationTotal.toLocaleString()} 剩余`,
      detail: Object.entries(migration).filter(([, n]) => n > 0).map(([k, n]) => `${k} ${n.toLocaleString()}`).join(' · ') || '全部完成',
      badge: migrationTotal > 0 ? '迁移中' : '完成',
      tone: (migrationTotal > 0 ? 'primary' : 'success') as StatusTone,
    },
  ].map((stage) => ({
    ...stage,
    retry: 'retry' in stage ? stage.retry : undefined,
    retryCount: 'retryCount' in stage ? stage.retryCount : 0,
  }))
})

const STAGE_GROUP_DEFS = [
  { key: 'acquire', title: '获取', subtitle: '发现与下载', keys: ['download'] },
  { key: 'process', title: '加工', subtitle: '媒体分析、封面回填、标签回填', keys: ['analysis', 'cover', 'tag'] },
  { key: 'archive', title: '归档与分发', subtitle: '上传到云端与归档索引', keys: ['upload', 'archive'] },
  { key: 'migrate', title: '数据迁移', subtitle: '旧目录统一为 series 结构', keys: ['migration'] },
]

const stageGroups = computed(() =>
  STAGE_GROUP_DEFS.map((group) => ({
    ...group,
    stages: group.keys
      .map((key) => stages.value.find((stage) => stage.key === key))
      .filter((stage): stage is (typeof stages.value)[number] => Boolean(stage)),
  })),
)
</script>
