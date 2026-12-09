<template>
  <v-container fluid class="pa-0 pa-sm-4">
    <v-card class="mb-3" variant="outlined">
      <v-card-text>
        <v-row dense align="center">
          <v-col cols="12" md="2">
            <v-select
              v-model="source"
              :items="sources"
              item-title="displayName"
              item-value="id"
              label="源站"
              density="comfortable"
              variant="outlined"
              hide-details
            />
          </v-col>
          <v-col cols="12" md="7">
            <v-text-field
              v-model="keyword"
              label="搜索标题 / 作者 / 标签"
              density="comfortable"
              variant="outlined"
              hide-details
              @keydown.enter="search"
            />
          </v-col>
          <v-col cols="12" md="3">
            <v-btn block color="primary" variant="flat" :loading="searching" @click="search">
              搜索
            </v-btn>
            <v-switch
              v-model="chineseOnly"
              :label="'只看汉化'"
              density="compact"
              hide-details
              class="ml-2"
            />
          </v-col>
        </v-row>
        <div class="text-caption text-medium-emphasis mt-2">
          下载在 Komga 进程内执行，完成后自动登记进库。
        </div>
      </v-card-text>
    </v-card>

    <v-card class="mb-3" variant="outlined">
      <v-card-title class="d-flex align-center">
        <span class="text-subtitle-1">搜索结果</span>
        <v-spacer />
        <span class="text-caption text-medium-emphasis">{{ resultInfo }}</span>
      </v-card-title>
      <v-card-text>
        <v-row dense>
          <v-col
            v-for="doc in docs"
            :key="doc.id"
            cols="6"
            sm="4"
            md="3"
            lg="2"
          >
            <v-card variant="outlined" class="h-100 d-flex flex-column">
              <v-img :src="coverUrl(doc)" height="200" contain class="bg-surface-variant">
                <template #placeholder>
                  <div class="d-flex align-center justify-center h-100">
                    <v-icon>i-mdi:image-off</v-icon>
                  </div>
                </template>
              </v-img>
              <v-card-text class="pa-2 flex-grow-0">
                <div class="text-body-2" style="height: 2.7em; overflow: hidden">{{ doc.name }}</div>
                <div class="text-caption text-medium-emphasis">
                  <v-chip
                    v-if="doc.chinese"
                    size="x-small"
                    color="primary"
                    variant="flat"
                    class="mr-1"
                  >
                    汉化
                  </v-chip>
                  <v-chip
                    v-else
                    size="x-small"
                    variant="tonal"
                    class="mr-1"
                  >
                    生肉
                  </v-chip>
                  <v-chip
                    v-if="doc.downloaded"
                    size="x-small"
                    color="success"
                    variant="flat"
                    class="mr-1"
                  >
                    已下载
                  </v-chip>
                  {{ doc.category }}<span v-if="doc.pages"> · {{ doc.pages }} 页</span>
                </div>
              </v-card-text>
              <v-card-actions class="pa-2 pt-0">
                <v-btn
                  block
                  size="small"
                  color="primary"
                  variant="flat"
                  :disabled="doc.queued || doc.downloaded"
                  @click="enqueue(doc)"
                >
                  {{ doc.downloaded ? '已下载' : (doc.queued ? '已入队' : (doc.isSeries ? '下载系列' : '下载')) }}
                </v-btn>
              </v-card-actions>
            </v-card>
          </v-col>
        </v-row>
        <div v-if="hasMore" class="text-center mt-3">
          <v-btn variant="text" :loading="searching" @click="loadMore">加载更多</v-btn>
        </div>
      </v-card-text>
    </v-card>

    <v-card variant="outlined">
      <v-card-title class="d-flex align-center flex-wrap ga-2">
        <span class="text-subtitle-1">队列</span>
        <v-chip size="x-small" color="warning" variant="tonal">下载中 {{ stats.running }}</v-chip>
        <v-chip size="x-small" variant="tonal">排队 {{ stats.queued }}</v-chip>
        <v-chip size="x-small" color="success" variant="tonal">完成 {{ stats.done }}</v-chip>
        <v-chip size="x-small" color="error" variant="tonal">失败 {{ stats.failed }}</v-chip>
        <v-spacer />
        <v-btn-toggle v-model="filter" mandatory density="compact" variant="outlined" divided>
          <v-btn value="all" size="small">全部</v-btn>
          <v-btn value="Running" size="small">下载中</v-btn>
          <v-btn value="Failed" size="small">失败</v-btn>
        </v-btn-toggle>
        <v-btn size="small" variant="text" @click="cleanup('Done')">清空完成</v-btn>
        <v-btn size="small" variant="text" @click="cleanup('Failed,Cancelled')">清空失败</v-btn>
        <v-btn size="small" variant="text" @click="loadQueue">刷新</v-btn>
      </v-card-title>
      <v-table density="comfortable">
        <thead>
          <tr>
            <th class="text-left">状态</th>
            <th class="text-left">类型</th>
            <th class="text-left">目标</th>
            <th class="text-left">页数</th>
            <th class="text-left">体积</th>
            <th class="text-left">信息</th>
            <th />
          </tr>
        </thead>
        <tbody>
          <tr v-for="job in filteredJobs" :key="job.id">
            <td style="min-width: 104px">
              <v-chip size="small" :color="stateColor(job.state)" variant="tonal">
                {{ stateLabel(job.state) }}
              </v-chip>
              <v-progress-linear
                v-if="job.state === 'Running'"
                indeterminate
                color="warning"
                height="3"
                class="mt-1"
              />
            </td>
            <td>{{ job.kind === 'series' ? '系列' : '单本' }}</td>
            <td style="max-width: 320px">
              <div class="text-body-2 text-truncate">{{ job.title || job.targetId }}</div>
              <div class="text-caption text-medium-emphasis">{{ job.sourceId }} · {{ job.targetId }}</div>
            </td>
            <td>{{ job.pages || '' }}</td>
            <td>{{ job.bytes ? (job.bytes / 1048576).toFixed(1) + ' MB' : '' }}</td>
            <td class="text-caption">{{ (job.message || '').substring(0, 60) }}</td>
            <td>
              <v-btn v-if="job.state === 'Queued'" size="small" variant="text" @click="cancel(job)">
                取消
              </v-btn>
              <v-btn
                v-if="job.state === 'Failed'"
                size="small"
                variant="text"
                color="primary"
                @click="retry(job)"
              >
                重试
              </v-btn>
            </td>
          </tr>
          <tr v-if="!filteredJobs.length">
            <td colspan="7" class="text-caption text-medium-emphasis">
              {{ filter === 'all' ? '队列为空' : '没有符合条件的任务' }}
            </td>
          </tr>
        </tbody>
      </v-table>
    </v-card>

    <v-snackbar v-model="snackbar" :timeout="2500">{{ snackbarText }}</v-snackbar>
  </v-container>
</template>

<script setup lang="ts">
const API = '/api/v1/download/native'

interface Doc {
  id: string
  name: string
  image: string
  category?: string
  pages?: number
  isSeries?: boolean
  chinese?: boolean
  queued?: boolean
  downloaded?: boolean
}

interface Job {
  id: string
  kind: string
  sourceId: string
  targetId: string
  state: string
  title?: string
  pages?: number
  bytes?: number
  message?: string
}

const source = ref('wnacg')
const sources = ref([{ id: 'wnacg', displayName: '绅士漫画（wnacg）' }])
const keyword = ref('')
const docs = ref<Doc[]>([])
const page = ref(1)
const filter = ref<'all' | 'Running' | 'Failed'>('all')
const hasMore = ref(false)
const jobs = ref<Job[]>([])
const resultInfo = ref('')
const filteredJobs = computed(() =>
  filter.value === 'all' ? jobs.value : jobs.value.filter((j) => j.state === filter.value),
)
const stats = computed(() => ({
  running: jobs.value.filter((j) => j.state === 'Running').length,
  queued: jobs.value.filter((j) => j.state === 'Queued').length,
  done: jobs.value.filter((j) => j.state === 'Done').length,
  failed: jobs.value.filter((j) => j.state === 'Failed').length,
}))
const searching = ref(false)
const chineseOnly = ref(true)
const snackbar = ref(false)
const snackbarText = ref('')

let timer: ReturnType<typeof setInterval> | undefined

async function jsonFetch<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(path, { credentials: 'same-origin', ...init })
  if (!res.ok) throw new Error(`HTTP ${res.status}`)
  return (await res.json()) as T
}

async function loadSources() {
  try {
    const list = await jsonFetch<Array<{ id: string; displayName: string }>>(`${API}/sources`)
    if (list.length) sources.value = list
  } catch {
    // 保留默认
  }
}

async function fetchPage(p: number) {
  const data = await jsonFetch<{ total?: number; docs?: Doc[] }>(
    `${API}/search/${source.value}?keyword=${encodeURIComponent(keyword.value)}&page=${p}` +
      `&chineseOnly=${chineseOnly.value}&preferChinese=true`,
  )
  const list = (data.docs || []).map((d) => ({ ...d, queued: false }))
  return { docs: list, total: data.total || 0 }
}

async function search() {
  if (!keyword.value.trim()) return
  page.value = 1
  searching.value = true
  resultInfo.value = '搜索中…'
  try {
    const data = await fetchPage(1)
    docs.value = data.docs
    hasMore.value = data.docs.length >= 20
    resultInfo.value = data.total ? `共 ${data.total} 条` : '无结果'
  } catch {
    resultInfo.value = '搜索失败'
  } finally {
    searching.value = false
  }
}

async function loadMore() {
  if (!keyword.value.trim()) return
  searching.value = true
  try {
    const next = page.value + 1
    const data = await fetchPage(next)
    if (!data.docs.length) {
      hasMore.value = false
      return
    }
    page.value = next
    docs.value = [...docs.value, ...data.docs]
    hasMore.value = data.docs.length >= 20
  } catch {
    toast('加载失败')
  } finally {
    searching.value = false
  }
}

async function enqueue(doc: Doc) {
  const path = doc.isSeries
    ? `${API}/queue-series/${source.value}/${doc.id}`
    : `${API}/queue/${source.value}/${doc.id}`
  try {
    await fetch(path, { method: 'POST', credentials: 'same-origin' })
    doc.queued = true
    toast(doc.isSeries ? '系列已入队' : '已入队')
    await loadQueue()
  } catch {
    toast('入队失败')
  }
}

// 封面统一走服务端代理（按源选出口，失败回退正文首图）
function coverUrl(doc: Doc) {
  return `${API}/cover/${source.value}/${doc.id}`
}

async function loadQueue() {
  try {
    jobs.value = await jsonFetch<Job[]>(`${API}/queue`)
  } catch {
    // 忽略轮询失败
  }
}

async function cleanup(state: string) {
  try {
    const res = await fetch(`${API}/queue/cleanup?state=${encodeURIComponent(state)}`, {
      method: 'POST',
      credentials: 'same-origin',
    })
    const data = (await res.json()) as { deleted?: number }
    toast(`已清掉 ${data.deleted ?? 0} 条`)
    await loadQueue()
  } catch {
    toast('清理失败')
  }
}

async function retry(job: Job) {
  try {
    await fetch(`${API}/queue/${job.id}/retry`, { method: 'POST', credentials: 'same-origin' })
    toast('已重新排队')
    await loadQueue()
  } catch {
    toast('重试失败')
  }
}

async function cancel(job: Job) {
  await fetch(`${API}/queue/${job.id}/cancel`, { method: 'POST', credentials: 'same-origin' })
  await loadQueue()
}

function stateLabel(state: string) {
  if (state === 'Done') return '完成'
  if (state === 'Failed') return '失败'
  if (state === 'Running') return '下载中'
  if (state === 'Queued') return '排队中'
  if (state === 'Cancelled') return '已取消'
  return state
}

function stateColor(state: string) {
  if (state === 'Done') return 'success'
  if (state === 'Failed') return 'error'
  if (state === 'Running') return 'warning'
  return 'default'
}

function toast(text: string) {
  snackbarText.value = text
  snackbar.value = true
}

onMounted(async () => {
  await loadSources()
  await loadQueue()
  timer = setInterval(loadQueue, 5000)
})

onUnmounted(() => {
  if (timer) clearInterval(timer)
})
</script>
