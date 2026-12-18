export const VisualStyles = ['cel', 'shanshui', 'mono'] as const
export type VisualStyle = (typeof VisualStyles)[number]

export const ThemeModes = ['light', 'dark', 'system'] as const
export type ThemeMode = (typeof ThemeModes)[number]

export interface VisualStyleMeta {
  id: VisualStyle
  name: string
  tagline: string
}

export const VisualStyleMetaList: VisualStyleMeta[] = [
  { id: 'cel', name: '赛璐璐分镜', tagline: '漫画 · 青蓝樱粉' },
  { id: 'shanshui', name: '山水册页', tagline: '宣纸 · 朱砂' },
  { id: 'mono', name: '焦墨白描', tagline: '纯黑白' },
]

export const ThemeModeMetaList: { id: ThemeMode; name: string; icon: string }[] = [
  { id: 'light', name: '明亮', icon: 'i-mdi:weather-sunny' },
  { id: 'dark', name: '深色', icon: 'i-mdi:weather-night' },
  { id: 'system', name: '系统', icon: 'i-mdi:theme-light-dark' },
]
