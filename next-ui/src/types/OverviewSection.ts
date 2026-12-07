import { defineMessages, type MessageDescriptor } from 'vue-intl'
import type { ClientSettingUserOverviewSection } from '@/types/ClientSettingsUser'

export const OverviewSectionValues = [
  'keep_reading',
  'on_deck',
  'recently_released_books',
  'recently_added_books',
  'recently_added_series',
  'recently_updated_series',
  'recently_read_books',
] as const

// CUSTOM FORK (2026-12-07)：默认不展示「最近添加的书籍」。
// 多卷作品在库里是「一章一个 Book」，按书籍列会把一个系列拆成 1/2/3/4 一堆卡片；
// 改用「最近添加的系列」一节，一个系列只出现一次。用户仍可在编辑区块里手动加回来。
// 「最近添加的书籍」「最近发行的书籍」都是书级：一个系列有几话就铺几张卡。
// 默认只保留系列级（最近添加的系列 / 最近更新），用户仍可手动加回。
const bookLevelSections = new Set(['recently_added_books', 'recently_released_books'])
const defaultSectionValues = OverviewSectionValues.filter((it) => !bookLevelSections.has(it))

export const OverviewSectionsDefault: ClientSettingUserOverviewSection[] = defaultSectionValues.map(
  (section) => ({
    section: section,
  }),
)

export type OverviewSection = (typeof OverviewSectionValues)[number]

export const overviewSectionMessages: Record<OverviewSection, MessageDescriptor> = defineMessages({
  keep_reading: {
    description: 'Overview section: keep reading',
    defaultMessage: 'Keep Reading',
    id: 'enum.OverviewSection.keep_reading',
  },
  on_deck: {
    description: 'Overview section: on deck',
    defaultMessage: 'On Deck',
    id: 'enum.OverviewSection.on_deck',
  },
  recently_released_books: {
    description: 'Overview section: recently released books',
    defaultMessage: 'Recently Released Books',
    id: 'enum.OverviewSection.recently_released_books',
  },
  recently_added_books: {
    description: 'Overview section: recently added books',
    defaultMessage: 'Recently Added Books',
    id: 'enum.OverviewSection.recently_added_books',
  },
  recently_added_series: {
    description: 'Overview section: recently added series',
    defaultMessage: 'Recently Added Series',
    id: 'enum.OverviewSection.recently_added_series',
  },
  recently_updated_series: {
    description: 'Overview section: recently updated series',
    defaultMessage: 'Recently Updated Series',
    id: 'enum.OverviewSection.recently_updated_series',
  },
  recently_read_books: {
    description: 'Overview section: recently read books',
    defaultMessage: 'Recently Read Books',
    id: 'enum.OverviewSection.recently_read_books',
  },
})
