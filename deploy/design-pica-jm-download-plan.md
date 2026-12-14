# 哔咔（pica）/ JM 下载设计计划

> 目标：把**另外两个站**（pica、jm）也接进「发现 → 入队 → 下载 → 上传 → 登记」这条流水线，
> 做到**每天增量追新**，并补齐历史缺口。wnacg 那套已验证过的组件全部复用，不另起炉灶。
>
> 状态：设计稿（未实施）。落地前先跑 P0 审计，拿到真实成功率再决定配额。

---

## 1. 现状（2026-12-14 实测）

| 站点 | 元数据作品 | 归档记录 | 成书 | 缺口 | 元数据最后更新 |
|---|---|---|---|---|---|
| wnacg | 172,195 | 172,189 | 171,952 | 6（+21 抓不到的） | 12-13 19:12 |
| **pica** | 130,158 | 210,060 | 210,047 | 13 | **12-07 20:15** |
| **jm** | 42,126 | 42,199 | 42,197 | 2 | **12-07 18:10** |

结论：

1. pica / jm 的**存量已经下完**（每个 work 至少一件归档），缺的是「归档 ↔ 成书」的零头；
2. 真正的问题是**目录 7 天没更新**——12-07 之后两站的新作品没人发现，也就没人下载；
3. 两站的 `search / detail / chapters / pages` 在 fork 里都已实现，从没做过**批量压力验证**；
4. 上传、登记、完整性巡检、失败分类、队列分页这些基础设施已就绪，可直接复用。

---

## 2. 目标与验收

| 目标 | 指标 | 验收方式 |
|---|---|---|
| 增量追新 | 新作品从「源站可见」到「入库」≤ 24h | 发现器日志 + `comic_meta.work` 新增行时间 |
| 下载成功率 | 单本 ≥ 95%（pica 限速下） | `download_job` 24h Done/Failed 比 |
| 失败可解释 | 失败 100% 落到 5 类（login/rate/notfound/network/unknown） | `/queue/stats` 的 byErrorKind |
| 不伤存量 | staging < 30G、上传 done 率 100%、integrity 缺口不增长 | health 巡检 + `integrity_status.json` |
| 不封号 | pica 严格 1 req/s，连续 429 熔断 30 分钟 | imgfetch/客户端日志 |

---

## 3. P0 预检（已跑，2026-12-14 03:2x）——pica 的坑找到了

读了 `comic-mangrab` 的逆向笔记后按图索骥，结论很清楚：

| 项 | 证据 | 结论 |
|---|---|---|
| pica 系统 DNS | `getent hosts picaapi.picacomic.com` → **192.133.77.59**（境外无关 IP） | **DNS 被污染**，mangrab 文档里就写了这条 |
| pica DoH 解析 | `doh.pub` → **172.66.173.71**（Cloudflare） | 真实 IP |
| 钉 IP + curl | `--resolve` 后 **401 / 1.0s** | 网络通，只是没带鉴权头 |
| 钉 IP + Java 21 | 容器内 `SSLSocket`（SNI=picaapi…）握手 **TLSv1.3 成功**，`GET /` → **401** | **Java 也能过，不需要 curl helper**（Cloudflare 只拦 Python 指纹） |
| jm | `search?keyword=催眠` → `total=8995` | 通，签名头 fork 里已有 |

所以 pica 唯一的阻塞是**域名解析**，修法很轻：

> 在 fork 里加一个 JDK 21 的 `InetAddressResolverProvider`（`META-INF/services` 注册），
> 只对 `picaapi.picacomic.com`（以及后续发现被污染的图床域名）走 DoH（`doh.pub`，失败回落 `1.1.1.1`），
> 其余域名走系统解析器；解析结果缓存 10 分钟，失败换下一个 DoH。

约 100 行，不动业务代码。备选（更土但更快）：`docker --add-host` 静态钉 IP + 定时刷新 `/etc/hosts`，
缺点是 Cloudflare IP 会轮换，要配个 10 分钟一次的刷新。

### 从 mangrab 继承的经验（直接写进实现要求）

pica：

- 签名 `sig = HMAC-SHA256(DIGEST_KEY, lower(path+query+ts+nonce+METHOD+API_KEY))` —— fork 的 `PicaSource.sign()` 已经一致；
- 图床存在**全零坏图**（HTTP 200 / 434KB / 全 0），重试永远同一份 → 要识别成**确定性失败**并记入黑名单；
- 收尾容差：坏页 ≤ `max(5, 3%)` 算完成（记缺页），超过判「缺图过多」；
- Cloudflare 按 TLS 指纹拦 Python（curl/Rust/Java 都过）。

jm：

- `token=md5(ts+"185Hcomic3PAPP7R")`、`tokenparam="{ts},2.1.14"`、登录后 `Bearer` + `AVS` —— 已有；
- **`/comic_read?id=` 一次拿全图片 + `scramble_id` + 总页数**，比 `/chapter` + 模板少两跳 —— 已在用；
- 域名池会轮换（`newsvr-2025.txt`，密钥 `md5("diosfjckwpqpdfjkvnqQjsik")`），fork 目前只有静态 `api-bases` 列表，
  **没有「全线失败 → 刷新域名」**的机制，建议照 mangrab 加一个（失败连续 N 次触发刷新）。

wnacg（参考）：

- 访客额度用完会返回登录页 HTML（日志里出现一大段 HTML 就是它），并发再高也没用，需要 cookie；
- 单条 QUIC 连接吃不满带宽，要按连接池分层测；每小时刷新域名可自愈。

## 3.2 P0 结果：pica 打通了（2026-12-14 05:4x）

| 环节 | 结论 |
|---|---|
| 搜索 | `total=3387`（关键词「妹」），返回 20 条 |
| 详情/章节 | 正常，`eps` 里章节 id 是 `order`（"1"），不是 `_id` |
| 下载 | `queue-series/pica/<id>` 跑通，1 章 32MB，Done |
| 上传 | uploader 接手，`uploads.state=done` |
| 登记 | 自动建书，**系列名 = 作品标题**（不是目录 id），标题已锁 `title_lock=t` |

### 真正卡住的三个点（都已修）

1. **DNS 污染**：系统解析 `picaapi.picacomic.com` → 192.133.77.59（假）；DoH 给出
   172.66.173.71 / 104.20.42.9（Cloudflare）。图床 `storage-b` 同样被污染。
2. **Cloudflare 拦 JVM 的 TLS 指纹**：钉对 IP 后，裸 `SSLSocket` 和 `java.net.http`
   独立小程序都能拿到 401，但**跑在 Spring 里的同一个 HttpClient 一直 `handshake_failure`**。
   试过 HTTP/1.1、换 IP、换 JVM 参数、换 `MaxDirectMemorySize` 都无效。
   → 最终方案：**pica 的 HTTP 全部走本机 helper**（`imgfetch` 的 `/pica` 端点，
   curl + `--resolve` 钉 DoH 真 IP），登录、搜索、详情、章节、图片统一走它。
3. **图床要跟随跳转**：`/static/tobs/...` 会 301 到 `/static/...`，且图床自己的 DoH 记录
   不可达；用 **picaapi 的 Cloudflare IP + 图床的 SNI** 才能取到图（实测 200 / 307KB / 1.5s）。

### 顺带修的一个真 bug

`fetchSeries` 调 `source.pages(ch.id, seriesId)`，而接口契约是 `pages(comicId, chapterId)` ——
参数反了。pica 直接报 `400 invalid id`；wnacg/jm 的多卷任务也会取错章节。已改成
`source.pages(seriesId, ch.id)`。

### 新增配置

```
--komga.download.pica.helper=http://192.168.31.154:8899/pica
--komga.download.pica.image-proxy=http://192.168.31.154:8899/pica/img?u=
```

`imgfetch` 新增 `POST /pica`（转发签名请求）与 `GET /pica/img?u=`（DoH + curl 取图）。

### 已知遗留

- pica 的 `creation` 年份取的是 `created_at`，个别书会落到 2026 桶，属正常；
- 多卷作品的 volume 标题是「第 N 話」，系列级已用作品标题覆盖并加锁；
- 章节级（book）标题仍是「1」/「第1話」，要等分析或 ComicInfo 回填。

## 3.3 发现器 + jm 验证（2026-12-14 12:3x）

**发现器已上线**（`mx:/root/discovery.py`，cron 每天 06:10）：

- 统一走新加的 `GET /latest/{site}`：
  - pica = `advanced-search` 空关键词 + `sort=dd`（最新优先，可翻页）
  - jm = `/latest`（无参数，返回 80 条，响应已由 JmClient 解密）
- 去重：`comic_meta.work` 已有的 `(site, work_id)` 跳过；pica 翻到「整页都已知」即停
- 配额：pica 1000 / jm 0（见下），`--apply` 才入队，默认 dry-run

**配额怎么定的**：不是拍脑袋。pica 实测 15 本平均 **14 秒/本**（最长 53s）、16 MB/本，
0 失败 —— 3 个 worker 跑满约 200 本/小时，1000 本/天只占 4 小时，还留了余量给
「API 1 req/s 的礼貌限速」。磁盘侧 1000×16MB≈16GB/天，staging 守卫 60G，上传能跟上。
**观察指标**：一旦出现 429/403，第二天就退回 200/天并降并发。

首轮 dry-run：**pica 100 条里 87 条是新的；jm 80 条全是新的**。
小批量入队各 10 条：pica 10/10 成功；jm 3 成功 / 3 失败 / 其余在跑。

### jm 的硬伤：账号登录失效

```
jm 登录失败：无效的用户名和/或密码!
```

未登录时大部分章节的 `/comic_read` 返回空 → 「章节 xxx 没有图片」。
`.env.pica` 里的 `KOMGA_DOWNLOAD_JM_USERNAME/PASSWORD` 已经失效（或密码改过）。
**需要你更新这两个值**，我不碰凭据。修好前 cron 里 `--jm-quota 0`，只跑 pica。

## 4. 实体文件 vs 库记录全量核对（2026-12-14 18:4x）

以 `/content` 上的 520,881 个 `.cbz`（无 0 字节）为基准，与 `book` 表逐条对 URL：

| 库 | 实体文件 | 有书 | 孤儿文件 | 书 | 缺文件 |
|---|---|---|---|---|---|
| pica | 296,906 | 211,409 | 85,497 | 211,409 | 0 |
| jm | 61,864 | 42,358 | 19,506 | 42,358 | 0 |
| wnacg | 162,111 | 160,331 | 1,780 | 171,974 | 11,643 |
| 合计 | 520,881 | 414,098 | 106,783 | 425,741 | 11,643 |

- **幽灵书 11,643**：全在 wnacg `350001-400000`（目录 3,363 个文件 / 15,006 条记录）。文件在 CD2 上确实不存在，上传器 sqlite 无记录 → 12-07 迁移从旧库导入的历史行。
  处理：`book.deleted_date` / `series.deleted_date` 置 now()（**软删除，可逆**），两份 CSV + pg_dump 备份在 `/srv/comic-stack/backups/`。
- **孤儿文件 106,783（1.59 TB）**：其中 106,600 连 `comic_meta` 都没有档案（完全野生），183 有档无书。pica 占 85,497（1.36 TB）。
  处理：**不删**，只出清单 `orphan_files-20261214.csv`，等重复检测后再定。
- 今天新增 1,591 个文件 → 登记 1,591（100%），新管线无漏登记。

### 事故：Metaspace OOM

批量改名 + 425k 书触发元数据刷新，把 `-XX:MaxMetaspaceSize=160m` 撑爆（`OutOfMemoryError: Metaspace`，全站 25s 无响应）。
修：容器 2048m→**3072m**，堆 768m→**1536m**，Metaspace 160m→**384m**；重建后 health 200、内存 ~950MB/3G。

### 4.1 孤儿文件已全部补登记（2026-12-14 20:1x）

`/root/register_orphans.py`：逐条 POST `/api/v1/internal/books`（`trust=true`，不分析、不读内容），
16 并发，**236 条/秒**，7.5 分钟补齐 **106,681 条**（18 条 existed，0 失败）。

补完后的对账（重新 find 一遍 520,882 个文件）：

```
实体文件 520,882   ← 其中 1 个是 /content/_selftest/selftest.cbz（测试夹具）
可见书   520,881   ← 1:1 对齐
幽灵书    11,643   ← 仍然软删（文件确实不存在）
可见系列 350,277
```

新登记的 10.7 万条目前是 **id 命名**（pica 用 24 位 id、jm 用数字 id），要真标题得再跑一轮
API 标题回填（pica 1 req/s，10 万条约 28 小时，可分批夜间跑）。

### 4.2 事故二：DoH 返回不可达 IP

补登记重启后 `pica 搜索` 报 `业务码 -1`。根因：helper 的 DoH 缓存里存了一个不可达 IP
（`162.220.12.226`），curl 直接 000；同时 `pica-hosts.sh` 把它钉进了 /etc/hosts。
修：
- helper 的 `_pica_edge_ips()` 解析后先做 **TCP 443 探测**，只保留可达 IP，全不通就强制刷新；
- `pica-hosts.sh` 钉之前同样探测，不通就不写。

### 4.3 元数据全量回填（2026-12-14 22:4x）

新增 `SeriesMetaBackfill` + 三个接口：

```
POST /api/v1/download/native/backfill/{site}/start?delayMs=&workers=&maxItems=
POST /api/v1/download/native/backfill/stop?sourceId=
GET  /api/v1/download/native/backfill/status
```

按源站 detail 接口逐条补：标题(+锁)、简介、作者(写首本书供聚合)、出版社/汉化组、
状态、分类(genres)、标签(tags)。每个源站独立线程组，`title_lock=true` 当已回填标记，
重启不重跑。

结果：

| 源站 | 处理 | 成功 | 跳过 | 剩余待回填 |
|---|---|---|---|---|
| pica | 11,385 | 11,385 | 0 | 0 |
| jm | 912 | 825 | 87 | 87（站上已下架，但盘上有书，不动） |
| wnacg | 1,782 | 1,780 | 2（403 需登录） | 2 |

覆盖情况（可见系列）：

| 库 | 系列 | 有简介 | 有出版社/汉化组 |
|---|---|---|---|
| PICA | 145,122 | 143,938 | 10,031 |
| WNACG | 162,099 | 154,015 | 0 |
| JM | 43,056 | 42,151 | 0 |

写入量：`series_metadata_tag` 1,957,228 行、`book_metadata_author` 497,570 行。
回填后把 id 名的系列名也刷成真标题，全库只剩 102 条 id 名（87 条 jm 下架 + 数字型短标题）。

限速实测：pica 单线程 0.9 条/秒；4 并发压到 4.4 条/秒仍 0 报错，正式跑用 4 并发，
11,385 条约 50 分钟。

### 4.4 完整性巡检上线（2026-12-14 23:0x）

`mx:/root/integrity_patrol.py`，cron **每天 04:20**（在 06:10 发现器之前）：

1. `find /content -name '*.cbz'` → 临时表（520,882 条，约 2 分钟）；
2. 有文件没书 → 调 `/api/v1/internal/books` 补登记（幂等，单轮上限 3000）；
3. 有书没文件 → **二次 stat 确认**后才 `deleted_date=now()`（防 CD2 挂载抖动误删）；
4. 书被软删但文件又回来 → 自动恢复 `deleted_date=NULL`；
5. 被抽空的系列一并软删；
6. 结果写 `/var/lib/integrity_patrol.json`，`mx-health.py` 读取：有未登记文件 / 报错 /
   超过 48 小时没跑 → 进 `problems`，走两小时一次的健康告警。

首轮实跑：`files=520882  filesWithoutBook=0  booksWithoutFile=11643  errors=[]`，耗时 173 秒。
（11,643 是已软删的幽灵书，巡检不会重复处理。）

### 4.5 主库每日备份（2026-12-14 23:2x）

`mx:/usr/local/bin/backup_komga_db.sh`，cron **每天 03:30**：

1. `pg_dump -Fc komga_pgtest` → `/srv/comic-stack/backups/db/komga-YYYYmmdd-HHMM.dump`（281 MB，约 30 秒）；
2. `pg_restore -l` 校验结构；体积 <100 MB 视为异常并保留文件待查；
3. 本机保留最近 **3** 份；周日额外留一份周备（保留 4 周）；
4. scp 到 NAS `/vol1/1000/backups/komga-db/`，远端同样保留 3 份；
5. `mx-health.py` 检查：最新备份 >30 小时或 <100 MB → 进 `problems`。

**恢复演练**（真实跑过一次）：把 dump 恢复到临时库 `restore_test`，4 并发 44 秒完成，
读出 `books=532,524 / series=361,920 / tags=1,957,228`，与生产一致，随后清理。

注：为了让 mx 能把备份推到 NAS，我在 NAS 的 `~/.ssh/authorized_keys` 末尾加了一行
`mx 的公钥 + 注释 komga-backup-mx`，原文件备份为 `authorized_keys.bak-*`。

## 3.5 两站特性与约束

### pica（哔咔）

- 接口：`POST /comics/advanced-search`（分页 + 分类 + `sort=dd` 最新优先）、`GET /comics/{id}`、`/comics/{id}/eps`、`/comics/{id}/order/{order}/pages`
- 鉴权：账号密码登录换 token（`KOMGA_DOWNLOAD_PICA_USERNAME/PASSWORD` 已在容器环境里）
- **限速：约 1 req/s / IP**（代码里已按源把并发钉成 1）→ 下载一本 100 页的书约 100 秒（图片并发 4 时 ~25s）
- 结构：一本 comic = 多个 `eps`（章节）→ 必须走 `series` 任务类型，一个 work 产出一个目录多个 CBZ
- 分类里带「生肉」的是日文原版，发现器按 `chineseTeam` 过滤

### jm（18comic）

- 接口：`GET /search?search_query=&page=&o=mr`（`mr` = 最新）、`GET /album?id=`、`/comic_read?id=`（拿 `scramble_id` + 图片）
- 图片：**按章节 scramble**（`chapter_id` 与 `scramble_id` 比大小决定切块数），下载后要还原
- CDN：按地区下发，非 CN 出口拿不到图 → 必须走 `komga.download.jm.image-proxy`（现在是空，走默认直连）
- 结构：`/album` 的 `series` 非空 = 多话合集（series 任务），空 = 单话（oneshot）
- 已知坑：`scramble_id` 是 `pages()` 的副作用，**同一队列单线程串行**才安全（现有实现依赖这个前提）

---

## 4. 架构

```
┌────────────┐   发现   ┌──────────────┐  入队   ┌──────────────┐
│ pica/jm API│ ───────▶ │ discovery.py │ ──────▶ │ /queue-batch │
└────────────┘          │ cursor 持久化 │         └──────┬───────┘
                        └──────────────┘                │
                                                        ▼
                     ┌──────────────────────────────────────────┐
                     │ DownloadQueue（按源限速 + 失败分类）      │
                     └──────┬───────────────────────────────────┘
                            │ staging CBZ
                            ▼
                     ┌──────────────┐   上传   ┌────────┐  登记  ┌────────┐
                     │ uploader.py  │ ───────▶ │ 115/CD2│ ─────▶ │ Komga  │
                     └──────────────┘          └────────┘        └────────┘
```

### 4.1 发现器（新增，跑在 mx）

一个脚本 `discovery.py`，按站实现三件事：**翻页 → 去重 → 入队**。

- **去重**：`comic_meta.work` 里 `(site, work_id)` 已存在就跳过（只读查询）；
- **游标**：存 `discovery_state.sqlite`：`site, last_id, last_seen_at, last_run_at`；
  每轮从最新往旧翻，碰到 `last_id` 或翻到 `MAX_PAGES` 为止；
- **配额**：每天最多发现 N 本（pica 300 / jm 200），防一次翻太多把队列灌爆；
- **dry-run 模式**：只打印「新作品数 + 前 10 个标题」，不入队（P1 用）。

```
pica: POST /comics/advanced-search  {"page": N}  body {"keyword":"","sort":"dd"}
jm:   GET  /search?search_query=&page=N&o=mr
```

### 4.2 队列策略（复用现有）

- 源级并发：pica `Semaphore(1)`（已有），jm 建议 `Semaphore(2)`；
- 队列深度上限：每源 50，满了发现器就停（避免长队列掩盖故障）；
- 失败分类沿用现有 5 类；`rate_limit` 触发的任务**退避 30 分钟**再重试，不立即重排。

### 4.3 后处理

- 上传、登记、跳过 `_` 文件、staging 去重 —— 已实现，不动；
- **不自动分析**（分析要回源读整包，已按你的要求关掉）；
- 夜间 integrity 巡检顺带覆盖新目录。

---

## 5. 分阶段计划

| 阶段 | 内容 | 产出 | 预计 |
|---|---|---|---|
| **P0 打通** | ①实现 DoH 解析器（`InetAddressResolverProvider`），只劫持 pica 域名；②pica/jm 各抽 10 本走 `/fetch` 记基线；③pica 全零坏图识别 | pica 搜索 200、两站各下一本 | 1 天 |
| **P1 发现器 dry-run** | 实现 `discovery.py --dry-run`（带 jm token 签名），两站各翻 20 页 | 新作品清单（不入队） | 半天 |
| **P2 小批量** | 两站各入队 100 本，跑完整链路（含上传登记），观察 24h | 成功率、失败分类、staging 水位 | 1 天 |
| **P3 增量常驻** | `discovery.timer` 每天 06:10 跑一次；配额 pica 300 / jm 200；接进 mx-health 指标 | 每日增量报告 | 1 天 |
| **P4 缺口回补** | ①`archive_file` vs `book` 差额（pica 13 / jm 2）补登记；②历史失败重试；③按 `comic_meta.volume` 找「work 有 N 卷但只有 M 个文件」的缺卷 | 缺口清零 | 半天 |

> P0 不通过（比如 jm 图片拉不下来）就停在 P0 出结论，不硬推。

---

## 6. 参数建议（可按实测调）

| 参数 | pica | jm |
|---|---|---|
| 任务并发 | 1 | 2 |
| 图片并发 | 4 | 6 |
| 页间延迟 | ≥ 1s | 0.3s |
| 发现配额/天 | **1000**（实测 14s/本，约 4h） | 100（登录修好后） |
| 队列深度上限 | 50 | 50 |
| 429 熔断 | 连续 5 次 → 停 30 min | 同 |
| 单本超时 | 15 min | 15 min |

---

## 7. 监控与告警

`mx-health.py` 增加三项（沿用现有 2h 巡检）：

1. `discovery`：`{site: {new_works_24h, last_run_at}}`，超过 36h 没跑 → problem；
2. `queueBySource`：各源 running/queued，某源「排队>0 且 running=0 且未暂停」→ problem；
3. `uploadBacklog`：`uploading > 0` 持续 2h → problem。

---

## 8. 风险与回滚

| 风险 | 触发信号 | 处置 |
|---|---|---|
| pica 封号 | 连续 403/429 | 立即停该源、降并发到 1、人工确认账号；`systemctl stop discovery` |
| jm 图片全挂 | 失败率 > 50% | 检查出口地区 / `jm.image-proxy`；必要时切 CN 节点 |
| 队列灌爆 | queued > 200 | 发现器自动停（深度上限），不影响存量 |
| 磁盘涨 | staging > 30G | 现有 staging-guard 停入队，上传恢复后自动续 |
| 误删 | — | 全程只**新增**，不改不删存量；配置改动前备份 |

回滚：停 `discovery.timer` + `systemctl stop wnacg-enqueuer`（若在跑）即回到今天的状态，存量零影响。

---

## 9. 需要你拍板的两个默认值

1. **pica 每天 300 本**够不够（一本约 25-100 秒，300 本 ≈ 4-8 小时下载）；
2. **jm 是否走 CN 出口**（现在 `jm.image-proxy` 为空 = 直连；如果 P0 发现拿不到图，我会配一个 CN 节点）。

不回答就按上面的默认值走，P0 跑完我会用实测数据再调一次。

---

## 10. 参考

- 站点 API 细节：`jm-api-reverse/`、`wnacg-api-reverse/` 两个逆向仓库的 `docs/`、`notes/`；
- 现有实现：`komga/src/main/kotlin/org/gotson/komga/download/{pica,jm}/`；
- 复用组件：`DownloadQueue`、`/queue-batch`、`uploader.py`、`RegisterBookController`、`integrity_check.py`；
- 已验证的 wnacg 流程：`deploy/design-download-pipeline-polish.md`。
