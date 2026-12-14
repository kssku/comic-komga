# 下载链路打磨（2026-12-13 凌晨）

本轮目标：把「搜索 → 批量入队 → 下载 → 上传 → 入库」这条链路从头到尾跑顺，
顺手修掉前端表格/筛选/移动端的历史欠账。全程只改 fork 代码，不动 Komga 上游逻辑。

## 1. 搜索页（next-ui/src/pages/download/search.vue）

| 问题 | 处理 |
|---|---|
| 一页一页点「加载更多」 | IntersectionObserver 无限滚动；哨兵在视口内但正在请求时记 `pendingLoad`，请求结束自动补一次（否则会卡住） |
| 只能一本一本下 | 批量模式：卡片勾选 + 全选 + 「入队 N 本」；服务端 `POST /queue-batch/{source}` 一次提交，先查 pending 去重 |
| 刷新后「已入队」丢失 | 后端 search 结果带 `queued`（查 download_job 的 Queued/Running）+ `downloaded` |
| 封面全空白 | 见第 3 节 |
| 手机上一行挤不下 | 源站/关键词/搜索竖排；搜索卡只在 ≥960px 吸顶 |
| 只看汉化时「共 N 条」误导 | 文案改「共 N 条（只显示汉化）」；`hasMore` 改用站内原始条数 `rawCount`，避免过滤后提前停 |

## 2. 下载队列（pages/download/queue.vue + DownloadQueue.kt）

- **书名**：`download_job` 加 `title` 列（Flyway `V20261213090000`），入队时写入；
  老数据仍按 `comic_meta.work` 兜底。队列/详情/卡片都显示真名，不再是数字 id。
- **分页**：表格换 `v-data-table-server`，走 `/queue/page?state=&limit=&offset=`；
  筛选从多选改成「全部/运行/排队/完成/失败」单选。统计没变化时不重拉，避免每 5s 闪 loading。
- **取消运行中任务**：原来只取消 Queued。现在 `cancel()` 对 Running 置协作标记，
  页级进度回调抛 `CancellationException`，执行器不吞（原来 `runCatching` 会吞掉），
  任务立刻收尾为 Cancelled。运行卡片上直接有 ✕。
- **系列进度**：`fetchSeries` 新增 `onChapter(done,total)`，队列按「第几章」记进度；
  单位在 UI 上区分「页 / 章」。
- **失败分类**：老失败行没有 message，归为 `legacy`（历史任务），不再混进「其它」；
  分组按数量倒序；只有失败任务参与批量重试（一次 `retry-batch` 请求）。
- **概览**：加「24h +N」与「已取消 N」。
- **移动端**：`md` 以下换卡片列表（状态 + 书名两行 + 进度条 + 体积/耗时 + 失败原因），
  底部上一页/下一页。

## 3. 封面代理（DownloadExecutor.fetchCoverCached）

根因：封面走 `komga.download.proxy`（mihomo 7890），实测 `t4.wnimg*.cfd` 全部 000/5s，
所以搜索页永远白板。修法：

1. wnacg 封面和正文一样走本机取图服务（imgfetch `:8899/fetch?u=`，直连 helper）；
2. 候选顺序改为「镜像根域优先，原域名 t4.wnacg.download 最后兜底」（原域名要等满超时才失败）；
3. 单独的超时 `komga.download.cover-timeout-seconds`（默认 6s，正文仍是 60s）；
4. 内存缓存：命中 2h / 未命中 5min，单飞锁避免同书并发重复回源；
5. 命中缓存实测 24ms，冷启动 1.2~3s。

## 4. 运行参数页（pages/download/settings.vue）

- 顶部「生效中 图 X / 任务 Y」来自 `/tuning`；滑块与生效值不一致时显示「未应用」+「应用」按钮。
- 应用后回填服务端 clamp 过的真实值（不再只是本地状态）。
- 「恢复默认」改成确认弹窗，默认值取启动配置（`defaultImages/defaultWorkers`），不再写死 12/3。
- CD2 卡片显示「已连接/不可达」，不可达时禁用线程滑块与暂停/恢复。

## 5. 性能指标页（ServerMetricsService）

`booksAdded24h` 一直是 0。原因：`book.created_date` 是**不带时区、存 UTC** 的列，
`now()` 是 timestamptz，JDBC 会话时区是 +08，比较时整体偏 8 小时。
改成 `(now() at time zone 'UTC') - interval '24 hours'`，四个 24h 指标一起改。
修完 24h 新增 858（与实际 862 一致，差值是采样时间差）。

## 6. 上传后自动入库（mx:/root/uploader.py + RegisterBookController）

原来链路断在最后一段：下载器写 staging → 上传器传到 115 → **Komga 不知道有新书**，
要等下一次全库扫描（423k 本，代价极高）。而下载时的 `register()` 用的是 staging 路径，
不在任何库根下，直接 `skipped`，所以 `message` 一直为空。

- 给上传器建了专用 API key（`user_api_key` 存 sha512，`/root/.komga-api-key` 0600）；
- `[done]` 分支新增 `komga_register(rel)`：`POST /api/v1/internal/books`
  `{relativePath:"/content/"+rel, trust:true}`（trust 不 stat FUSE，单条毫秒级）；
- `RegisterBookController` 的元数据查询加兜底：按路径查不到时用「文件名（单行本）/目录名（多卷）」
  去 `comic_meta.work` 查一次 —— 下载器写的是 work 表，没有 archive_file.rel_path，
  不兜底书名就只剩数字 id；
- 一次性回填：把上传器状态库里 1099 条 done 记录全部登记，结果 `created 1093 / existed 5 / skipped 1`，
  1098 本全部拿到真标题。

## 验证记录

- 搜索「催眠」：11424 条，批量勾 3 本 → 入队 3 本 → 卡片变「已入队」；
- 滚动到底自动加载第二页（13 → 32 张卡）；
- 队列：运行卡显示书名/速度/ETA，取消按钮可用；失败分类「历史任务 24 / 需登录 8 / 不存在 1」；
- 设置页：生效值、未应用、恢复默认确认、CD2 已连接；
- 指标页：24h 新增 858；
- 库：WNACG 书籍 171904，最近一小时新增 1098 本且全部有真标题。

## 7. 补完：上传即分析 + 隐藏已下载（04:25 追加）

- 上传器 `[done]` 后除了登记，还调 `POST /api/v1/download/native/thumbnail/{bookId}`：
  刚写完的包还在 CD2 本地缓存里，这时候分析最便宜，书立刻有封面和页数（>200MB 的包跳过）。
- 登记接口 `existed` 分支也返回 `bookId`（原来只回 message），否则重复登记拿不到 id、分析就断了。
- 搜索页加「隐藏已下载」开关（默认开），结果条显示「已隐藏 N 本已下载」。
- 历史失败行（legacy）在启动时把 `done_pages/failed_pages/page_states` 清零，
  列表里不再出现「8/40 失败」这种假进度。
- 上传器跳过 `_` 开头的自检文件（`_selftest/`）。

端到端实测（412636，13 页单本）：
`Queued → Running → Done 13/13`（staging 10.4MB）→ `uploads.state=done` →
`book created` → `media READY, page_count 13` → 缩略图 200/626KB，系列标题正确。

## 8. 运维面（04:45 追加）

- **队列全局暂停**：`DownloadQueue.paused`（AtomicBoolean），worker 轮询时跳过；跑完手上的任务就停，
  Queued 的留在库里。接口 `POST /queue/pause|resume`，`/queue/stats` 带 `paused`；
  队列页工具栏一个按钮切换，暂停时概览条挂「队列已暂停」。
  实测：暂停后新入队任务 6 秒仍是 Queued（正常 <0.5s 就会开跑），恢复后正常取任务。
- **健康检查纳入下载队列**：`mx-health.py` 用上传器那把 API key 读 `/queue/stats`，
  「排队 > 0 且运行 = 0 且没暂停」直接进 `problems`，跟着现有的 2h 巡检报出来。
- **设置页显示在传文件**：CD2 卡片现在列出最多 5 个在传文件（文件名 / 已传 / 总大小 / 进度条 / 状态 / 错误）。
  顺手修了个字段名 bug：前端读 `globalBytesPerSecond`，后端实际叫 `bytesPerSecond`，
  所以速度一直是「—」。
- **上传器清理暂存重复副本**：重新下载同一本会留下同名 staging 文件，原来因为 rel 已存在被跳过、
  永远删不掉；现在发现挂载里大小一致就直接删（`[dedup]`）。

## 遗留（下轮）

1. 单任务「暂停」（现在是取消，重试从头再来）；
2. 上传器 `stuck` 会进 `mx-health.py` 的 problems（跟着 2h 巡检报），但没有即时推送通道；
3. 历史 1098 本已上传但未分析（回填时只登记、没分析），封面要等首次打开或手动批量分析。
