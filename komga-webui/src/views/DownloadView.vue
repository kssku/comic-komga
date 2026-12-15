<template>
  <v-container fluid>
    <v-row dense align="center">
      <v-col cols="12" md="2">
        <v-select
          v-model="source"
          :items="sources"
          item-text="displayName"
          item-value="id"
          label="源站"
          dense
          outlined
          hide-details
        />
      </v-col>
      <v-col cols="12" md="7">
        <v-text-field
          v-model="keyword"
          label="搜索标题 / 作者 / 标签"
          dense
          outlined
          hide-details
          @keydown.enter="search"
        />
      </v-col>
      <v-col cols="12" md="3">
        <v-btn color="primary" :loading="searching" block @click="search">搜索</v-btn>
      </v-col>
    </v-row>

    <v-row dense class="mt-2">
      <v-col cols="12">
        <div class="text-caption grey--text">
          {{ resultInfo }}
        </div>
      </v-col>
    </v-row>

    <v-row dense>
      <v-col
        v-for="doc in docs"
        :key="doc.id"
        cols="6"
        sm="4"
        md="3"
        lg="2"
      >
        <v-card outlined>
          <v-img :src="doc.image" height="240" contain class="grey darken-3">
            <template v-slot:placeholder>
              <v-row class="fill-height ma-0" align="center" justify="center">
                <v-icon large>mdi-image-off</v-icon>
              </v-row>
            </template>
          </v-img>
          <v-card-text class="pa-2">
            <div class="text-body-2" style="height: 3em; overflow: hidden">{{ doc.name }}</div>
            <div class="text-caption grey--text">
              {{ doc.category }}<span v-if="doc.pages"> · {{ doc.pages }} 页</span>
            </div>
            <v-btn
              class="mt-2"
              x-small
              block
              color="primary"
              :disabled="doc.queued"
              @click="enqueue(doc)"
            >
              {{ doc.queued ? '已入队' : (doc.isSeries ? '下载系列' : '下载') }}
            </v-btn>
          </v-card-text>
        </v-card>
      </v-col>
    </v-row>

    <v-row class="mt-4">
      <v-col cols="12">
        <div class="d-flex align-center mb-2">
          <div class="text-subtitle-1">队列</div>
          <v-spacer/>
          <v-btn small text @click="loadQueue">刷新</v-btn>
        </div>
        <v-simple-table dense>
          <thead>
          <tr>
            <th>状态</th>
            <th>类型</th>
            <th>目标</th>
            <th>页数</th>
            <th>体积</th>
            <th>信息</th>
            <th/>
          </tr>
          </thead>
          <tbody>
          <tr v-for="job in jobs" :key="job.id">
            <td>
              <v-chip x-small :color="stateColor(job.state)" text-color="white">{{ job.state }}</v-chip>
            </td>
            <td>{{ job.kind === 'series' ? '系列' : '单本' }}</td>
            <td>{{ job.sourceId }} / {{ job.targetId }}</td>
            <td>{{ job.pages || '' }}</td>
            <td>{{ job.bytes ? (job.bytes / 1048576).toFixed(1) + ' MB' : '' }}</td>
            <td class="text-caption">{{ (job.message || '').substring(0, 60) }}</td>
            <td>
              <v-btn v-if="job.state === 'Queued'" x-small text @click="cancel(job)">取消</v-btn>
            </td>
          </tr>
          <tr v-if="!jobs.length">
            <td colspan="7" class="text-caption grey--text">队列为空</td>
          </tr>
          </tbody>
        </v-simple-table>
      </v-col>
    </v-row>

    <v-snackbar v-model="snackbar" timeout="2500">{{ snackbarText }}</v-snackbar>
  </v-container>
</template>

<script lang="ts">
import Vue from 'vue'

const API = '/api/v1/download/native'

export default Vue.extend({
  name: 'DownloadView',
  data() {
    return {
      source: 'wnacg',
      sources: [{id: 'wnacg', displayName: '绅士漫画（wnacg）'}],
      keyword: '',
      docs: [] as any[],
      jobs: [] as any[],
      resultInfo: '',
      searching: false,
      snackbar: false,
      snackbarText: '',
      timer: 0 as any,
    }
  },
  async created() {
    try {
      const res = await fetch(`${API}/sources`, {credentials: 'same-origin'})
      if (res.ok) {
        const list = await res.json()
        this.sources = list.map((s: any) => ({id: s.id, displayName: s.displayName}))
      }
    } catch (e) { /* 保持默认 */ }
    this.loadQueue()
    this.timer = setInterval(this.loadQueue, 5000)
  },
  beforeDestroy() {
    clearInterval(this.timer)
  },
  methods: {
    async search() {
      if (!this.keyword.trim()) return
      this.searching = true
      this.resultInfo = '搜索中…'
      try {
        const res = await fetch(`${API}/search/${this.source}?keyword=${encodeURIComponent(this.keyword)}&page=1`, {credentials: 'same-origin'})
        const data = await res.json()
        this.docs = (data.docs || []).map((d: any) => ({...d, queued: false}))
        this.resultInfo = data.total ? `共 ${data.total} 条` : '无结果'
      } catch (e) {
        this.resultInfo = '搜索失败'
      } finally {
        this.searching = false
      }
    },
    async enqueue(doc: any) {
      const path = doc.isSeries
        ? `${API}/queue-series/${this.source}/${doc.id}`
        : `${API}/queue/${this.source}/${doc.id}`
      try {
        await fetch(path, {method: 'POST', credentials: 'same-origin'})
        doc.queued = true
        this.toast(doc.isSeries ? '系列已入队' : '已入队')
        this.loadQueue()
      } catch (e) {
        this.toast('入队失败')
      }
    },
    async loadQueue() {
      try {
        const res = await fetch(`${API}/queue`, {credentials: 'same-origin'})
        if (res.ok) this.jobs = await res.json()
      } catch (e) { /* 忽略 */ }
    },
    async cancel(job: any) {
      await fetch(`${API}/queue/${job.id}/cancel`, {method: 'POST', credentials: 'same-origin'})
      this.loadQueue()
    },
    stateColor(state: string) {
      if (state === 'Done') return 'success'
      if (state === 'Failed') return 'error'
      if (state === 'Running') return 'warning'
      return 'grey'
    },
    toast(text: string) {
      this.snackbarText = text
      this.snackbar = true
    },
  },
})
</script>
