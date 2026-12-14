/** 下载模块共享的类型与小工具（store / composable / 组件都用这里）。 */

export const DOWNLOAD_API = '/api/v1/download/native'

export interface Doc {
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

export interface Job {
  id: string
  kind: string
  sourceId: string
  targetId: string
  state: string
  title?: string
  pages?: number
  donePages?: number
  failedPages?: number
  errorKind?: string
  bytes?: number
  message?: string
  startedAt?: string
  finishedAt?: string
}

export { apiJson } from '@/functions/api'

export function stateLabel(state: string) {
  if (state === 'Done') return '完成'
  if (state === 'Failed') return '失败'
  if (state === 'Running') return '下载中'
  if (state === 'Queued') return '排队中'
  if (state === 'Cancelled') return '已取消'
  return state
}

export function stateColor(state: string) {
  if (state === 'Done') return 'success'
  if (state === 'Failed') return 'error'
  if (state === 'Running') return 'warning'
  return undefined
}

export function durationText(job: Job) {
  if (!job.startedAt) return '—'
  const start = new Date(job.startedAt).getTime()
  const end = job.finishedAt ? new Date(job.finishedAt).getTime() : Date.now()
  const s = Math.max(0, Math.round((end - start) / 1000))
  if (s < 60) return `${s}s`
  if (s < 3600) return `${Math.floor(s / 60)}m`
  return `${Math.floor(s / 3600)}h${Math.floor((s % 3600) / 60)}m`
}

export function truncate(text: string | undefined, n: number) {
  if (!text) return ''
  return text.length > n ? text.slice(0, n) + '…' : text
}
