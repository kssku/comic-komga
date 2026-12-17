import type { StatusTone } from '@/functions/status'

export type HistoryCategory = {
  key: string
  label: string
  icon: string
  tone: StatusTone
  types: string[]
}

export const HISTORY_CATEGORIES: HistoryCategory[] = [
  { key: 'import', label: '导入', icon: 'i-mdi:import', tone: 'primary', types: ['BookImported'] },
  { key: 'convert', label: '转换', icon: 'i-mdi:archive-refresh', tone: 'info', types: ['BookConverted'] },
  { key: 'delete', label: '删除', icon: 'i-mdi:delete-outline', tone: 'error', types: ['BookFileDeleted', 'SeriesFolderDeleted'] },
  { key: 'cleanup', label: '清理', icon: 'i-mdi:broom', tone: 'warning', types: ['DuplicatePageDeleted'] },
  { key: 'other', label: '其他', icon: 'i-mdi:help-circle-outline', tone: 'neutral', types: [] },
]

export function historyCategory(type: string): HistoryCategory {
  return HISTORY_CATEGORIES.find((category) => category.types.includes(type)) ?? HISTORY_CATEGORIES[HISTORY_CATEGORIES.length - 1]
}

const REASON_LABELS: Record<string, string> = {
  'File was deleted by user request': '用户请求删除文件',
  'File was deleted because it was empty': '文件为空，已删除',
  'Folder was deleted because it was empty': '目录为空，已自动删除',
  'File was deleted after conversion to CBZ': '转换为 CBZ 后删除原文件',
  'File was deleted to import an upgrade': '升级导入时删除旧文件',
}

export function historyReasonText(reason?: string): string {
  if (!reason) return '—'
  return REASON_LABELS[reason] ?? reason
}

export function historyUpgradeText(value?: string): string {
  if (!value) return '—'
  if (value === 'Yes') return '是'
  if (value === 'No') return '否'
  return value
}
