# 前端逻辑优化计划（next-ui）

> 2026-12-11 · 审计范围：`next-ui/src`（不含 generated）
> 方法：静态扫描（轮询/请求/错误处理/i18n/组件规模）+ 抽查 fork 新增代码
> 目标：**先修正确性与资源泄漏，再统一结构，最后做性能与体验**

---

## 1. 现状数据

| 指标 | 数值 |
|---|---|
| Vue 文件 | 276 |
| TS 文件 | 367 |
| 代码量（不含 generated） | ~56,800 行 |
| 最大组件 | `BookView.vue` 638 行、`TransientBooksTable.vue` 594、`SeriesView.vue` 581 |
| 轮询点 | 3 处（metrics / JobDetail / download composable） |
| 直连 `fetch` 的文件 | 17（其中 mocks 7 个，实际 10） |
| `catch {}` 静默吞错 | 16 处 |
| i18n 调用 | 744 处 |
| fork 新增页面 | 6 个（download 4 + media/analysis + server/metrics），**全部硬编码中文、全部直连 fetch** |

---

## 2. 问题清单

### P0 · 正确性与资源泄漏

| # | 问题 | 证据 | 影响 |
|---|---|---|---|
| 1 | 任务详情抽屉的轮询**没有 onUnmounted 清理** | `components/download/JobDetail.vue:187`（`setInterval`），组件内无卸载清理 | 抽屉开着时切页/刷新，定时器继续跑，重复请求 |
| 2 | 指标页轮询**不感知页面可见性** | `pages/server/metrics.vue:254`，`setInterval(load, 5000)` 无 `document.hidden` 判断 | 后台标签页每 5s 打一次接口，白耗服务端 |
| 3 | 轮询**无 in-flight 保护**，用 `setInterval` | `composables/download.ts:155`、`metrics.vue:254`、`JobDetail.vue:187` | 请求慢于间隔时会叠加并发（网络差时雪崩） |
| 4 | 指标页**一次失败就把整页换成错误态** | `metrics.vue:247-252`（`error.value = true` 后 `v-if` 优先） | 偶发 500/超时导致数据白屏，丢失上一次好数据 |
| 5 | 媒体分析页 **4 个计数串行 await**，且失败无重试 | `pages/media/analysis.vue:170`（for + await）、`:166`（catch 置 0/空） | 4 个 RTT 串行；接口挂时永久显示 `…`，用户无法判断 |

### P1 · 结构一致性

| # | 问题 | 证据 | 影响 |
|---|---|---|---|
| 6 | fork 页面绕过 SDK 直连 `fetch` | `download/*.vue`、`media/analysis.vue`、`server/metrics.vue`、`composables/download.ts` | 鉴权/错误处理/类型各自为政；后端改路由容易漏改 |
| 7 | fork 页面**硬编码中文**，未走 i18n | 上述 6 个页面 | 切语言不生效；与 Komga 规范（`$formatMessage` + id）冲突 |
| 8 | 轮询逻辑分散在组件里，**没有共享 store** | 3 处独立实现 | 将来做「全局任务角标」要再写一遍；跨页统计不一致 |
| 9 | `catch {}` 静默吞错 16 处 | 全仓扫描 | 队列/指标刷新失败无提示，用户以为「卡住」 |

### P2 · 性能与体验

| # | 问题 | 证据 | 影响 |
|---|---|---|---|
| 10 | 下载搜索页入队后**不刷新队列角标** | `pages/download/search.vue`（无共享队列状态） | 用户要切到队列页才看到 |
| 11 | 分析页批量提交后**无进度反馈** | `analysis.vue` 仅 snackbar | 不知道队列消化到哪了 |
| 12 | 详情抽屉 URL 未同步 `?job=` | `download/queue.vue` | 刷新/分享丢失状态（设计稿要求过） |
| 13 | 大组件逻辑与模板耦合（600 行级） | `BookView.vue` 等 | 改动风险高、review 成本高 |

---

## 3. 优化设计

### 3.1 统一轮询器 `usePolling`（解决 P0-1/2/3）

```ts
// composables/usePolling.ts
export function usePolling(fn: () => Promise<void> | void, opts: {
  interval?: number        // 默认 5000
  hiddenInterval?: number  // 后台降频，默认 interval * 4
  immediate?: boolean
}) {
  let timer: ReturnType<typeof setTimeout> | undefined
  let running = false
  let disposed = false

  async function tick() {
    if (disposed) return
    if (!running) {
      running = true
      try { await fn() } finally { running = false }
    }
    const hidden = document.visibilityState === 'hidden'
    timer = setTimeout(tick, hidden ? (opts.hiddenInterval ?? (opts.interval ?? 5000) * 4) : (opts.interval ?? 5000))
  }
  onMounted(() => { if (opts.immediate !== false) tick(); else timer = setTimeout(tick, 0) })
  onUnmounted(() => { disposed = true; if (timer) clearTimeout(timer) })
  document.addEventListener('visibilitychange', ...) // 切回来立即 tick
}
```

要点：
- **递归 setTimeout** 而非 setInterval → 天然不叠加；
- `running` 标志防重入；
- 页面隐藏降频 4 倍，恢复可见立即刷新；
- `onUnmounted` 一定清。

替换三处：`metrics.vue`、`JobDetail.vue`、`composables/download.ts`。

### 3.2 错误可见化（解决 P0-4/P1-9）

统一策略：

| 场景 | 行为 |
|---|---|
| 首次加载失败 | 显示 `EmptyStateNetworkError` + 重试按钮 |
| 轮询失败（已有数据） | **保留旧数据**，顶部细条 `v-alert density=compact` 提示「数据可能不是最新（上次成功 HH:mm:ss）」 |
| 连续失败 ≥3 次 | 升级为 toast（`useMessagesStore`），每 60s 最多一次 |

改造点：`metrics.vue` 的 `error` 语义从「错误态」改为「stale 标记」；`useDownloadQueue.loadQueue` 返回成功/失败并暴露 `lastSuccessAt`。

### 3.3 请求层收口（解决 P1-6）

```ts
// composables/api.ts
export async function api<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(path, { credentials: 'same-origin', ...init })
  if (res.status === 401) throw new ApiError('unauthorized', 401)
  if (!res.ok) throw new ApiError(await res.text(), res.status)
  return res.json()
}
```

- fork 页面统一走 `api()`（或生成的 `komga*` SDK），不再裸 `fetch`；
- 仅图片/文件下载类保留原样。

### 3.4 下载队列 store（解决 P1-8 / P2-10）

```ts
// stores/download.ts（Pinia）
export const useDownloadStore = defineStore('download', () => {
  const jobs = ref<Job[]>([])
  const stats = computed(...)
  const lastSuccessAt = ref<number>()
  usePolling(load, { interval: 5000 })
  return { jobs, stats, load, lastSuccessAt }
})
```

收益：
- 全站一份数据，搜索页入队后角标立刻变；
- 切页不重复轮询（store 单例）；
- 详情页只额外轮询 `/queue/{id}`。

### 3.5 i18n 收口（解决 P1-7）

- fork 文案统一 `$formatMessage`，id 前缀 `fork.download.*` / `fork.metrics.*` / `fork.media_analysis.*`；
- 保留现有 id 风格（短随机串），中文放语言包；
- 验收：fork 页面 `grep -P '[\x{4e00}-\x{9fa5}]'` 为 0（注释除外）。

### 3.6 大组件拆分（解决 P2-13，低优先）

只做**低风险抽取**，不改行为：
- `BookView.vue` → `BookToolbar` / `BookDetailsPanel` / `BookComicPanel`（各 <200 行）；
- `TransientBooksTable.vue` 的批量操作逻辑抽 `useBulkImport`。

### 3.7 媒体分析页修正（P0-5）

```ts
const [all, unknown, ready, error, unsupported] = await Promise.all([...])
```
- 总数用四类之和（已实现）；
- 失败时保留 `…` 并给「重试」按钮，不静默置 0。

---

## 4. 分期与工作量

| 期 | 内容 | 预估 | 风险 |
|---|---|---|---|
| **P0 修复** | usePolling + 替换 3 处；错态改为 stale；分析页 Promise.all + 重试 | 0.5 天 | 低 |
| **P1 结构** | 请求层 `api()` 收口；i18n 迁移 fork 页面；错误 toast 策略 | 1.5 天 | 中（文案迁移量大） |
| **P2 体验** | 下载 store；入队刷新角标；`?job=` 同步 | 1 天 | 中（需回归下载页） |
| **P3 重构** | 大组件拆分试点 2 个 | 1 天 | 低（纯抽取） |

---

## 5. 验收指标

| 指标 | 现状 | 目标 |
|---|---|---|
| 后台标签页轮询 | 每 5s 一次 | 降频 4 倍（20s） |
| 打开 3 个页面时并发轮询 | 3 条独立 | ≤2 条（store 共享） |
| 轮询失败导致白屏 | 会 | 0（保留旧数据） |
| fork 页面硬编码中文 | 6 个页面 | 0 |
| 裸 `fetch`（非图片/文件） | 6 处 | 0 |
| 内存泄漏（切页后定时器） | 存在 | 0（Leak 检查 DevTools） |
| `npm run type-check` | 未跑通基线 | 保持通过 |

---

## 6. 风险与规避

| 风险 | 规避 |
|---|---|
| store 化轮询影响现有页面行为 | 保持 `useDownloadQueue` 的对外 API 不变，内部改委托给 store |
| i18n 迁移引入错 id | 先只迁移 fork 页面，运行 `i18n:compile` 校验，缺 id 回退 defaultMessage |
| 大组件拆分引发回归 | 只抽模板与无副作用逻辑，逐步替换，不做状态重构 |
| 轮询降频导致指标看起来「卡住」 | 页面上显示「上次更新 HH:mm:ss」，切回前台立即刷新 |
