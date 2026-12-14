# 下载页二期设计方案：真实进度与任务详情

> 2026-12-11 · 承接一期（拆页 + 队列表格 + 热调参）
> 现状：`download_job` 只有 `PAGES`（总页数），前端「运行中」只能转圈，看不到进度。

---

## 1. 目标

| 目标 | 现在 | 二期后 |
|---|---|---|
| 单本进度 | 转圈 | `12/48 · 25%` + 进度条，2 秒刷新 |
| 失败定位 | 一行错误文本 | 页级网格：哪几页挂了、为什么 |
| 剩余时间 | 全局估算 | 按任务速率算单本 ETA |
| 错误可读 | 原始异常 | 分类标签：限流 / 无权限 / 超时 / 连接重置 |

不做的事：不做单页重试（留三期，需要新接口 + 分片重下）；不改下载主流程的并发模型。

---

## 2. 后端改动

### 2.1 迁移（Flyway）

新增 `V20261211090000__download_job_progress.sql`，postgres 与 sqlite 各一份（目录 `komga/src/flyway/resources/db/migration/{postgresql,sqlite}/`）：

```sql
ALTER TABLE DOWNLOAD_JOB ADD COLUMN DONE_PAGES   int  NOT NULL DEFAULT 0;
ALTER TABLE DOWNLOAD_JOB ADD COLUMN FAILED_PAGES int  NOT NULL DEFAULT 0;
-- 紧凑编码：逗号分隔的 "页码:状态"，0=待下 1=完成 2=失败，只记非 0
ALTER TABLE DOWNLOAD_JOB ADD COLUMN PAGE_STATES  text NULL;
```

- 默认值保证老数据兼容（全 0）。
- `PAGE_STATES` 只存异常与完成，80 页量级 < 1KB，不用 jsonb。
- 不建索引：只按 `id` 读。

### 2.2 执行器：进度回调

`DownloadExecutor.downloadPages(...)` 增加参数：

```kotlin
progress: ((done: Int, failed: Int, states: String) -> Unit)? = null
```

- 每页完成/失败后写 `AtomicIntegerArray`（下标=页码，0/1/2）；
- 回调**节流**：距上次 ≥ 1s 或全部结束时触发一次，避免 80 页打 80 次 UPDATE；
- 结束时无论节流都刷一次终态。

调用方（`DownloadQueue.runJob` / `downloadSeries` 循环）把 jobId 传下去，落库：

```sql
UPDATE DOWNLOAD_JOB
   SET DONE_PAGES = ?, FAILED_PAGES = ?, PAGE_STATES = ?
 WHERE ID = ?
```

失败页同时在 `MESSAGE` 里保留首条失败原因（沿用现状），详情抽屉再展示完整列表。

### 2.3 API 字段

`GET /api/v1/download/native/queue`（列表，轻量）：

```json
{ "id": "...", "state": "Running", "pages": 48, "donePages": 12,
  "failedPages": 0, "bytes": 0, "startedAt": "2026-12-11T03:20:00Z",
  "finishedAt": null, "message": null }
```

`GET /api/v1/download/native/queue/{id}`（详情，新增）返回同上 + `pageStates`：

```json
{ "pageStates": "0:1,1:1,2:1,...,17:2", "failedPages": [17, 33] }
```

后端把编码解析成数组再返回，前端不碰字符串格式。

### 2.4 错误分类（后端给码，前端给文案）

在失败页记录时归类，新增字段 `ERROR_KIND varchar(24)`（同迁移）：

| kind | 触发 | 前端文案 |
|---|---|---|
| `rate_limit` | HTTP 429 / 连续 reset 后仍失败 | 限流 |
| `forbidden` | HTTP 403 | 无权限 |
| `timeout` | `HttpTimeoutException` / `context deadline` | 超时 |
| `reset` | `ECONNRESET` / `IOException` | 连接重置 |
| `notfound` | HTTP 404 | 页面缺失 |
| `other` | 兜底 | 失败 |

`MESSAGE` 仍保留原始异常文本，抽屉里折叠显示。

---

## 3. 前端改动

### 3.1 队列页（`pages/download/queue.vue`）

列改为：

| 列 | 内容 |
|---|---|
| 状态 | 现有 chip |
| 标题 | 标题 + `源站 · 页数`（现有） |
| 进度 | `12/48` + `v-progress-linear`（height 4，rounded），Running 有值才有进度条 |
| 体积 / 耗时 | 现有 |
| ⋯ | 现有菜单 + 「查看详情」 |

- 进度列宽 140，右对齐；`Queued` 显示 `—`。
- 行点击（非选择框区域）打开详情抽屉，URL 带 `?job=<id>`。

### 3.2 任务详情（`TempDrawer`，右侧 420）

```
标题                                     [×]
[下载中] wnacg · 单本 · 48 页
─────────────────────────────────────
进度  12/48  ▓▓░░░░░░  25%
速度  1.2 MB/s        已用 2m14s     剩余 ≈ 2m50s
体积  18.2 MB
─────────────────────────────────────
页面
■ ■ ■ ■ ■ ■ ■ ■ ■ ■
■ ■ □ □ □ □ □ □ □ □
□ □ □ □ □ □ □ □ □ □
□ □ □ □ □ □ □ □ □ □
□ □ □ □ □ □ □ □ □ □
□ □ □ □ □ □ □ □ □ □
■ 完成  ■ 失败  □ 待下
─────────────────────────────────────
失败页 (2)
  第 18 页  限流       [重试整本]
  第 34 页  连接重置
─────────────────────────────────────
[重试]  [取消]                 原始错误 ▾
```

- 网格：每行 10 个 16×16 方块，`v-tooltip` 显示页码与状态。
- 失败页列表最多 20 条，超出显示「还有 N 页」。
- 原始错误用 `v-expansion-panels` 折叠，避免吓人。
- 抽屉轮询 `/queue/{id}`，2s；关闭即停。

### 3.3 进度与 ETA 计算

```ts
const pct = computed(() => job.pages ? Math.round((job.donePages / job.pages) * 100) : 0)
const remaining = computed(() => {
  const elapsed = (Date.now() - new Date(job.startedAt!).getTime()) / 1000
  if (!job.donePages || elapsed <= 0) return null
  const perPage = elapsed / job.donePages
  return Math.round(perPage * (job.pages - job.donePages))
})
```

不使用后端推的速率，避免两套算法。

### 3.4 错误分类展示

`errorLabel(kind)` 映射表放 `composables/download.ts`；未知 kind 回退到 `message` 截断。

---

## 4. 性能与风险

| 风险 | 处理 |
|---|---|
| 每页一写 DB | 节流 1s + 终态必写；80 页任务最多 ~80 次写，可接受 |
| `PAGE_STATES` 膨胀 | 只记非 0 页；`pages` 上限 500 时约 2KB |
| 列表接口变慢 | 列表**不返回** `pageStates`，详情单独取 |
| 老数据 | 新列 DEFAULT 0，前端 `donePages ?? null` 判空 |
| Flyway 双库 | postgres/sqlite 各写一份，注意 sqlite `datetime` 类型差异 |
| 并发写同一行 | 每个 job 只有一个执行线程写它，无竞争 |

---

## 5. 实施顺序与工作量

| 步骤 | 内容 | 预估 |
|---|---|---|
| 2.1 | 迁移 + `DownloadQueue.list()` 选新列（先跑通字段透出） | 2h |
| 2.2 | `DownloadExecutor` 进度回调 + 节流落库 | 3h |
| 2.3 | `/queue/{id}` 详情接口 + 错误分类 | 2h |
| 2.4 | 队列进度列 + 行点击 + 详情抽屉 | 4h |
| 2.5 | 联调：真跑一本，核对页数与网格一致 | 1h |

合计约 **1.5 个工作日**。

---

## 6. 验收标准

1. 下单一本 40 页漫画，队列进度在 2s 内从 `0/40` 走到 `40/40`，完成后变「完成」。
2. 人为断代理制造失败：详情抽屉里失败页数与 `MESSAGE` 里提及的页号一致。
3. 打开/关闭抽屉不影响轮询与下载速度（对比吞吐 ±10%）。
4. 100 条队列时列表接口响应 < 200ms（不含 pageStates）。
5. 刷新页面后 `?job=<id>` 能恢复抽屉打开状态。
6. 老 job（迁移前）打开详情不报错，显示 `—`。

---

## 7. 三期（可选）

- 单页重试：`POST /queue/{id}/retry-pages?pages=17,33`，需要把已下载页缓存到临时目录。
- 页级缩略图预览（借 `cover` 接口思路）。
- 全局吞吐趋势图（记录每分钟完成字节）。
