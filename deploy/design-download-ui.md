# 下载页前端设计方案（Komga fork）

> v2 · 2026-12-11 · 与 Komga 现有风格对齐
> 现状文件：`next-ui/src/pages/download.vue`（402 行，Vuetify 3 + `<script setup>`）
> 后端前缀：`/api/v1/download/native`

---

## 1. 目标

把「搜索框 + 队列表」的工具页，改成**能盯着跑、能随手调、出错能救**的下载工作台，同时保持与 Komga 其他页面**同一套视觉语言**——用户不应该觉得这是外挂进来的页面。

| 目标 | 现状 | 设计后 |
|---|---|---|
| 一眼看出多快、还剩多久 | 无 | 顶部指标条：吞吐 / 计数 / 预估 / 代理池 |
| 单本进度可见 | 只有转圈 | `12/48` + `v-progress-linear` |
| 运行中可调参 | 改命令行重启 | TempDrawer 调优面板，滑块即生效 |

**不做的事**：不引入新 UI 框架、不写自绘表格/滚动条、不新增自定义颜色 token、不硬编码中文文案。

---

## 2. Komga 风格基线（对齐清单）

| 维度 | 规范 | 出处 |
|---|---|---|
| 框架 | Vuetify 3 + **MD3 blueprint** | `plugins/vuetify.ts` |
| 主题色 | `primary #005ed3` / `secondary #fec000` / `accent #ff0335`（暗色 `primary #78baec`） | 同上 |
| 状态色 | 只用主题的 `success` / `warning` / `error` / `info`，不自定义 | 全站 |
| 表格 | `v-data-table` / `v-data-table-server` + `fixed-header` + `mobile-breakpoint="md"` | `HistoryTable.vue`、`import/readlist/Table.vue` |
| 工具栏 | 表格 `#top` 内 `v-toolbar flat`，标题带 `v-icon size="x-small" color="medium-emphasis" start` | `HistoryTable.vue` |
| 空态 | `EmptyStateNetworkError` / `EmptyStateLoading` / `v-empty-state` | `components/EmptyState*.vue` |
| 抽屉 | `TempDrawer`（`v-navigation-drawer` temporary，`location="end"`，自带关闭按钮） | `TempDrawer.vue` |
| 卡片 | `v-card variant="outlined"`，封面 `v-img contain` + `bg-surface-variant` | 现有下载页 |
| 输入 | `density="comfortable" variant="outlined" hide-details` | 现有下载页 |
| 按钮 | 主操作 `color="primary" variant="flat"`；次要 `variant="text"`；列表内 `size="small"` | 全站 |
| 图标 | `i-mdi:*`（主）/ `i-tabler:*`（辅助），不引第三方图标 | 全站 |
| 文案 | 全部 `$formatMessage({ id, defaultMessage, description })`，不硬编码 | 全站 |
| 动效 | 只用 Vuetify 内建 transition，不自造 keyframes；尊重 `prefers-reduced-motion` | 全站 |

---

## 3. 信息架构

```
下载页（沿用 v-container fluid class="pa-0 pa-sm-4"）
├── 指标条  v-card variant="outlined"
│   ├── 吞吐 4.8 MB/s
│   ├── 运行 4 · 排队 18 · 完成 379 · 失败 38（v-chip tonal）
│   ├── 剩余预估 ≈8h20m
│   └── 代理池 5/5（圆点）+ [调优] → TempDrawer
├── v-tabs（搜索 / 队列 18）
└── 内容
    ├── 搜索：工具栏卡片 + 卡片网格（复用现有结构）
    └── 队列：v-data-table（工具条 + 行操作 + 批量）
```

标签用 `v-tabs` / `v-tab`（Komga 已有此模式），队列角标用 `v-badge`。

---

## 4. 线框

### 4.1 桌面（≥1280）

```
┌──────────────────────────────────────────────────────────────┐
│ [4.8 MB/s] 运行4 排队18 完成379 失败38   ≈8h20m   代理5/5 [调优]│  ← v-card outlined
├──────────────────────────────────────────────────────────────┤
│  搜索发现 │ 队列 18                                            │  ← v-tabs
├──────────────────────────────────────────────────────────────┤
│ 源站▾  关键词____________________  [只看汉化]  [搜索]          │
│ ┌────┐ ┌────┐ ┌────┐ ┌────┐ ┌────┐ ┌────┐                   │
│ │封面│ │封面│ │封面│ │封面│ │封面│ │封面│                   │
│ │标题│ │标题│ │标题│ │标题│ │标题│ │标题│                   │
│ │汉化│ │生肉│ │已下│ │汉化│ │汉化│ │汉化│                   │
│ │[下载]│ │[已入队]│ ...                                       │
│ └────┘ └────┘ └────┘ └────┘ └────┘ └────┘                   │
├──────────────────────────────────────────────────────────────┤
│ ▸ 队列  [全部][运行][排队][失败]        [清空失败] [刷新]       │  ← #top v-toolbar
│ ☐ 状态   标题            页数 进度       体积    耗时   ⋯     │  ← v-data-table
│ ☐ ●运行  月刊xxx         12/48 ▓▓░░░░   18.2MB  2m    ⋯     │
│ ☐ ○排队  短篇集          —              —      —     ⋯     │
│ ☐ ✓完成  系列第3卷       82/82 ▓▓▓▓▓▓   96.4MB  4m    ⋯     │
│ ☐ ✕失败  某作品 429      33/60 ▓▓▓░     41.0MB  1m   [重试]  │
└──────────────────────────────────────────────────────────────┘
```

### 4.2 移动（<600）

`v-data-table` 的 `mobile-breakpoint="md"` 会自动转卡片列表，无需另写一套；指标条改两行、`v-tabs` 保持横向滚动。

---

## 5. 组件规格（对齐 Komga 实现）

### 5.1 指标条

```vue
<v-card variant="outlined">
  <v-card-text class="d-flex flex-wrap align-center ga-3">
    <div class="text-h6">4.8 <span class="text-caption">MB/s</span></div>
    <v-chip size="small" variant="tonal" color="warning">运行 4</v-chip>
    <v-chip size="small" variant="tonal">排队 18</v-chip>
    <v-chip size="small" variant="tonal" color="success">完成 379</v-chip>
    <v-chip size="small" variant="tonal" color="error">失败 38</v-chip>
    <v-spacer />
    <span class="text-caption text-medium-emphasis">≈ 8h 20m</span>
    <v-btn size="small" variant="text" prepend-icon="i-mdi:tune">调优</v-btn>
  </v-card-text>
</v-card>
```

- 吞吐由轮询算（`bytes` 差值 / 时间，10s 滑动窗口），为 0 时显示 `—`。
- 代理池用 5 个 `v-icon i-mdi:circle size="x-small"`，`color="success"` / `color="error"`。
- 数字更新只在值变化时替换，不做滚动动画（表格里滚动会晃眼）。

### 5.2 搜索区

保持现有结构（`v-select` + `v-text-field` + `v-btn` + `v-switch`），仅补：

- 搜索中：结果区用 `EmptyStateLoading` 或骨架 `v-skeleton-loader`。
- 空结果：`EmptyStateSearchNoResults`（已有组件）。
- 网络错误：`EmptyStateNetworkError`。

### 5.3 结果卡片

沿用现有实现（`v-card variant="outlined"` + `v-img height="200" contain` + 汉化/生肉 `v-chip size="x-small"`），补三处：

1. 入队按钮改为状态机（文案与 disabled 同现有逻辑，加 loading）。
2. 卡片加 `v-checkbox`（`density="compact" hide-details`）支持批量。
3. 已下载徽章用 `color="success" variant="flat"`，已入队用 `color="info" variant="tonal"`。

### 5.4 队列表（核心）

用 `v-data-table`，**不手写表格**：

```vue
<v-data-table
  v-model="selected"
  :headers="headers"
  :items="jobs"
  item-value="id"
  show-select
  select-strategy="page"
  fixed-header
  mobile-breakpoint="md"
  :sort-by="[{ key: 'state', order: 'asc' }]"
>
  <template #top>…v-toolbar flat + chip-group 筛选…</template>
  <template #no-data><EmptyStateLoading v-if="loading" /><v-empty-state v-else … /></template>
  <template #[`item.state`]="{ item }">…v-chip + 运行中 v-progress-linear…</template>
  <template #[`item.progress`]="{ item }">…12/48 + v-progress-linear…</template>
  <template #[`item.actions`]="{ item }">…v-menu ⋯（详情/重试/取消）…</template>
</v-data-table>
```

- 排序、sticky 表头、固定列、移动端卡片、批量选择**全部由 Vuetify 提供**，不写自定义动画。
- 筛选条：`v-chip-group multiple filter color="primary"`（照抄 `import/readlist/Table.vue`）。
- 工具条按钮：`v-btn variant="text" size="small"`，危险操作（清空失败）先 `v-dialog` 二次确认。
- 状态列配色：Running `warning`、Queued `secondary`（或 tonal 无彩色）、Done `success`、Failed `error`、Cancelled 灰色。
- 进度列：`text-caption` + `v-progress-linear height="4" rounded`。

### 5.5 任务详情：TempDrawer

```vue
<TempDrawer v-model="detailOpen" location="end">
  <div class="pa-4">…标题 / 状态 / 进度 / 页级网格 / 错误 / 重试…</div>
</TempDrawer>
```

- 打开时写 `?job=<id>`，关闭清除（与 Komga 过滤参数一致的做法）。
- 页级网格：`v-row dense` 内小方块，颜色用 `success` / `warning` / `error`，无数据时不显示。
- 错误区：`v-alert type="error" variant="tonal"` + 分类文案（429 限流 / 403 无权限 / 超时）。

### 5.6 调优：TempDrawer

```
运行参数                     [恢复默认]
图片并发  [——●——] 40   1–64
任务并发  [——●——] 4    1–24
────────────────────────
代理池
● HK|Ms     2.35 MB/s
● TW|Ms     1.46 MB/s
○ SG|Ls|2   不可用
```

- `v-slider`（`thumb-label="always"`、`step`、`min/max`），`@end` 时 `POST /tuning`（松手才发，拖动不发）。
- 代理池列表 `v-list density="compact"` + 圆点 `v-icon`。
- 失败提示用 `v-snackbar`（现页面已用）。

---

## 6. 状态与反馈（复用 Komga 组件）

| 场景 | 组件 |
|---|---|
| 首次加载 | `v-skeleton-loader` 或 `EmptyStateLoading` |
| 队列为空 | `v-empty-state`（icon `i-mdi:download-off`，文案走 i18n） |
| 搜索无结果 | `EmptyStateSearchNoResults` |
| 网络错误 | `EmptyStateNetworkError` |
| 操作结果 | `v-snackbar`（现页面已有） |
| 危险确认 | `v-dialog` + `v-btn color="error"` |

轮询：页面可见 2s、隐藏 15s；只请求 `/queue` 一次，指标条复用。

---

## 7. 视觉细节（全部来自主题，不新增）

| 项 | 值 |
|---|---|
| 页面容器 | `v-container fluid class="pa-0 pa-sm-4"` |
| 区块间距 | `mb-3` |
| 卡片内边距 | `v-card-text` 默认 / 紧凑处 `pa-2` |
| 标题 | `text-subtitle-1`（区块）、`text-body-2`（行） |
| 辅助文字 | `text-caption text-medium-emphasis` |
| 徽章 | `v-chip size="small" variant="tonal"`，状态用主题色 |
| 暗色模式 | 自动跟随主题，颜色只用主题变量，不写死 hex |

---

## 8. 文案与 i18n

- 新增文案统一 `$formatMessage({ id: '<短随机id>', defaultMessage: '…', description: '下载页：…' })`。
- 中文文案由语言包提供（`next-ui/src/locales/zh.json` 或对应机制），代码里只放英文 defaultMessage。
- 不在模板里硬编码中文——现有页面里的「汉化 / 下载」等字符串上线前一并迁进 i18n。

---

## 9. 后端需要补的字段

| 接口 | 字段 | 说明 |
|---|---|---|
| `GET /queue` | `donePages` | 已完成页数（现在只有总数） |
| | `startedAt` / `finishedAt` | 耗时列 |
| | `pageStates` | 详情页网格（可后置） |
| `GET /tuning` | `proxies` | `[{name, speed, available}]` |
| `GET /stats` | `throughputBps` / `remainingBytes` | 可选，前端也能算 |

最小可行：只加 `donePages`。

---

## 10. 实施分期

### 一期（1–2 天，无后端改动）
- 指标条（吞吐前端算）
- `v-tabs` 拆分搜索 / 队列
- `v-data-table` 替换手写 `<v-table>`：排序、批量、移动端卡片、chip 筛选
- 调优 TempDrawer（复用 `/tuning`）
- 文案迁 i18n

### 二期（2–3 天）
- `donePages` → 进度列 + 行内进度条
- 任务详情 TempDrawer（聚合进度）
- 错误分类（429 / 403 / 超时）

### 三期（可选）
- `pageStates` 页级网格
- 代理池健康 + 测速结果
- 剩余时间趋势

---

## 11. 验收标准

1. 与现有页面并排看不出两套设计：卡片 outlined、按钮尺寸、chip tonal、暗色模式一致。
2. 1280×800 无横向滚动；100 行排序/筛选 <100ms。
3. 移动端 390×844：表格自动转卡片，全功能可用。
4. 调优改 `images` 后 15s 内指标条反映变化。
5. 断网 10s 内出现 `EmptyStateNetworkError` 或 banner，恢复自动清除。
6. 新增文案 100% 有 i18n id，无硬编码中文。
7. 键盘可完成：搜索 → 选中 → 入队 → 切队列 → 重试。
