<template>
  <v-dialog
    v-model="open"
    max-width="640"
    scrollable
  >
    <v-card>
      <v-text-field
        v-model="query"
        autofocus
        placeholder="搜索页面 / 系列 / 书…"
        variant="plain"
        hide-details
        class="pa-2"
        prepend-inner-icon="i-mdi:magnify"
        @keydown.esc="open = false"
        @keydown.enter="openFirst"
      />
      <v-divider />
      <v-list
        v-if="items.length"
        density="compact"
        lines="two"
      >
        <v-list-item
          v-for="item in items"
          :key="item.id"
          :title="item.title"
          :subtitle="item.subtitle"
          @click="go(item)"
        >
          <template #prepend>
            <v-icon :icon="item.icon" />
          </template>
        </v-list-item>
      </v-list>
      <div
        v-else
        class="pa-6 text-center text-medium-emphasis text-body-small"
      >
        {{ loading ? '搜索中…' : '没有匹配项' }}
      </div>
      <v-divider />
      <div class="px-3 py-2 text-body-small text-medium-emphasis">
        Ctrl/Cmd + K 打开 · Esc 关闭 · Enter 打开第一项
      </div>
    </v-card>
  </v-dialog>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { apiJson } from '@/functions/api'
import { useUserLibraries } from '@/composables/libraries'

interface Item {
  id: string
  title: string
  subtitle?: string
  icon: string
  to: string
}

const router = useRouter()
const open = ref(false)
const query = ref('')
const loading = ref(false)
const seriesResults = ref<Item[]>([])
const bookResults = ref<Item[]>([])
const { librariesRaw } = useUserLibraries()

const pages: Item[] = [
  { id: 'p-pipeline', title: '流水线总览', subtitle: '页面', icon: 'i-mdi:pipe', to: '/pipeline' },
  { id: 'p-queue', title: '下载队列', subtitle: '页面', icon: 'i-mdi:download', to: '/download/queue' },
  { id: 'p-search', title: '搜索下载', subtitle: '页面', icon: 'i-mdi:magnify', to: '/download/search' },
  { id: 'p-settings', title: '运行参数', subtitle: '页面', icon: 'i-mdi:tune', to: '/download/settings' },
  { id: 'p-metrics', title: '服务器指标', subtitle: '页面', icon: 'i-mdi:chart-line', to: '/server/metrics' },
  { id: 'p-activity', title: '活动', subtitle: '页面', icon: 'i-mdi:history', to: '/server/activity' },
  { id: 'p-analysis', title: '媒体分析', subtitle: '页面', icon: 'i-mdi:chart-donut', to: '/media/analysis' },
  { id: 'p-history', title: '阅读历史', subtitle: '页面', icon: 'i-mdi:history', to: '/history' },
]

const libItems = computed<Item[]>(() =>
  (librariesRaw.value ?? []).map((lib) => ({
    id: `lib-${lib.id}`,
    title: lib.name,
    subtitle: '书库',
    icon: 'i-mdi:bookshelf',
    to: `/libraries/${lib.id}/series`,
  })),
)

const staticItems = computed<Item[]>(() => [...pages, ...libItems.value])

const items = computed<Item[]>(() => {
  if (!query.value.trim()) return staticItems.value
  const q = query.value.trim().toLowerCase()
  return [
    ...staticItems.value.filter((i) => i.title.toLowerCase().includes(q)),
    ...seriesResults.value,
    ...bookResults.value,
  ]
})

let timer: ReturnType<typeof setTimeout> | undefined
watch(query, (value) => {
  if (timer) clearTimeout(timer)
  const q = value.trim()
  if (!q) {
    seriesResults.value = []
    bookResults.value = []
    loading.value = false
    return
  }
  loading.value = true
  timer = setTimeout(() => void doSearch(q), 250)
})

async function doSearch(q: string) {
  const body = JSON.stringify({ condition: { allOf: [{ title: { operator: 'contains', value: q } }] } })
  try {
    const [series, books] = await Promise.all([
      apiJson<{ content?: Array<Record<string, any>> }>('/api/v1/series/list?page=0&size=6', {
        method: 'POST',
        body,
      }),
      apiJson<{ content?: Array<Record<string, any>> }>('/api/v1/books/list?page=0&size=6', {
        method: 'POST',
        body,
      }),
    ])
    if (query.value.trim() !== q) return
    seriesResults.value = (series.content ?? []).map((s) => ({
      id: `s-${s.id}`,
      title: s.metadata?.title || s.name || s.id,
      subtitle: '系列',
      icon: 'i-mdi:bookshelf',
      to: `/series/${s.id}`,
    }))
    bookResults.value = (books.content ?? []).map((b) => ({
      id: `b-${b.id}`,
      title: b.metadata?.title || b.name || b.id,
      subtitle: b.seriesTitle ? `书 · ${b.seriesTitle}` : '书',
      icon: 'i-mdi:book-open-page-variant',
      to: `/book/${b.id}`,
    }))
  } catch {
    seriesResults.value = []
    bookResults.value = []
  } finally {
    if (query.value.trim() === q) loading.value = false
  }
}

function go(item: Item) {
  open.value = false
  void router.push(item.to)
}

function openFirst() {
  if (items.value.length) go(items.value[0]!)
}

function onKeydown(e: KeyboardEvent) {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    open.value = !open.value
  }
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  if (timer) clearTimeout(timer)
})
</script>
