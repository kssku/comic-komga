# 服务器「性能指标」页设计方案

> 目标页：`/server/metrics`（官方当前是 `EmptyStateConstruction`，纯占位）
> 2026-12-11 · 基于本机真实部署（mx / Komga 1.30.1 fork / PG16 内嵌 / 417k 本书）

---

## 1. 为什么值得做

现在想知道「服务器怎么样」只有三条路：SSH 上机 `docker stats`、`psql` 手查、看日志。
管理员要的是一个页面：**CPU 高不高、堆够不够、库多大、下载卡没卡、磁盘还剩多少**。

这一页不做花哨监控大屏，只回答五个问题：

1. 机器现在累不累？（CPU / 负载 / 内存）
2. JVM 会不会 OOM？（堆 / GC / 线程）
3. 库长到多大了？（书/系列/页数、DB 体积）
4. 后台在干什么？（任务队列、扫描、下载）
5. 有没有东西快满了？（磁盘、失败率）

---

## 2. 数据源盘点（已在本机确认）

| 数据 | 来源 | 成本 | 备注 |
|---|---|---|---|
| 堆 / GC / 线程 / uptime | Micrometer `/actuator/metrics` | 极低 | `jvm.memory.used`、`jvm.gc.pause`、`jvm.threads.live`、`process.uptime` |
| 进程 CPU | `process.cpu.usage` | 极低 | 容器内是进程视角 |
| 系统 CPU / 负载 | `system.cpu.usage`、`system.load.average.1m` | 低 | 容器里读的是宿主机 cgroup |
| HTTP 请求量/耗时 | `http.server.requests` | 低 | 可选，每小时聚合 |
| 库规模（书/系列/页） | DB `count(*)` | **高**（417k 行） | 用 `pg_class.reltuples` 近似，误差 ~1% |
| DB 体积 | `pg_database_size()` | 低 | 实测 2662 MB |
| 表体积 | `pg_total_relation_size()` | 低 | book 262MB / series 137MB |
| 磁盘剩余 | `FileStore`（`/content` 是 CloudFS FUSE） | **中**（FUSE 可能卡） | 2s 超时 + 5min 缓存 |
| 任务队列 | Komga `TaskQueue` 计数 | 低 | 扫描/分析任务 |
| 下载队列 | `download_job` 聚合 | 低 | 运行/排队/失败/24h 字节 |
| 扫描活动 | 最近一次 library scan 记录 | 低 | 是否在跑、上次耗时 |

**结论**：除了 `count(*)` 和 FUSE 磁盘，其余都是微秒级，可以 15s 采一次。

---

## 3. 架构

```
┌─────────────────────────────────────────────────┐
│ MetricsSampler（@Scheduled 每 15s，单线程）      │
│  ├─ Micrometer gauges      （无 IO）             │
│  ├─ DB 聚合（下载/任务，索引查询）               │
│  ├─ 近似计数（reltuples，缓存 10min）            │
│  └─ 磁盘 statvfs（超时 2s，缓存 5min）           │
│            ↓                                     │
│   RingBuffer（内存，240 点 = 1 小时）            │
└─────────────────────────────────────────────────┘
            ↓
GET /api/v1/server/metrics   （ADMIN）
  {
    "current": { "cpu": 12.3, "heapUsed": 512, ... },
    "series":  { "cpu": [ ... 240 点 ... ],
                 "heapUsed": [ ... ],
                 "downloadBytes": [ ... ] }
  }
```

三条硬约束：

1. **不落库**：指标全在内存环形缓冲，重启即清空，不给 PG 增加写压力。
2. **不引新依赖**：Micrometer 已有（actuator 已在），不加 Prometheus registry。
3. **采样必须便宜**：目标 < 20ms；每个子项独立 try/catch，单项失败该字段为 `null`，页面照常渲染。

---

## 4. 指标清单（第一期）

### 4.1 系统

| key | 说明 | 单位 |
|---|---|---|
| `cpuUsage` | 进程 CPU（近 1 分钟均值） | % |
| `load1m` | 系统 1 分钟负载 | — |
| `memUsed` / `memTotal` | 容器内存 | MB |
| `diskFree` / `diskTotal` | `/content` 剩余（超时则 null） | GB |
| `diskFreeCovers` | `/covers` 所在卷 | GB |

### 4.2 JVM

| key | 说明 | 单位 |
|---|---|---|
| `heapUsed` / `heapMax` | 堆使用（`-Xmx768m`） | MB |
| `gcCount` / `gcTime` | 累计 GC 次数/耗时 | 次 / ms |
| `threads` | 活线程数 | — |
| `uptime` | 进程运行时长 | s |

### 4.3 库

| key | 说明 |
|---|---|
| `books` / `series` / `pages` | 近似总数（reltuples） |
| `dbSize` | 库体积 MB |
| `booksAdded24h` | 近 24h 新增（`book.created_date` 索引） |
| `scanRunning` | 扫描是否在跑（bool） |

### 4.4 运行时

| key | 说明 |
|---|---|
| `taskQueue` | 待处理任务数 |
| `dlRunning` / `dlQueued` / `dlFailed` | 下载队列 |
| `dlBytes24h` | 近 24h 下载字节（`download_job.finished_at`） |
| `dlSpeed` | 当前吞吐（复用下载页算法） |

---

## 5. 前端设计（沿用服务器设置页视觉）

```
容器  v-container fluid pa-0 pa-sm-4        （与 /server/settings 一致）
┌ 系统 ──────────────────────────────────────┐
│ CPU 12%     负载 0.8     内存 3.2/14 GB     │
│ 磁盘 /content 122 TB 可用   ⚠ 若 <10% 标红  │
│ ▁▂▃▅▆▅▃▂  ← 1 小时 sparkline               │
├ 库 ─────────────────────────────────────────┤
│ 417,429 本   335k 系列   2.6 GB 数据库      │
│ 近 24h +1,204 本                           │
├ 下载 ───────────────────────────────────────┤
│ 运行 3 · 排队 21 · 失败 1 · 24h 128 GB      │
├ JVM ────────────────────────────────────────┤
│ 堆 512/768 MB   线程 64   GC 12 次/0.3s     │
│ uptime 3d 4h                                │
└─────────────────────────────────────────────┘
```

- **不用图表库**：sparkline 用内联 `<svg>` + `<polyline>`，约 30 行，零依赖（next-ui 现在没有任何 chart 包）。
- 布局：2 列网格（≥1280），单列（<960）；每块一张 `v-card`，标题用 `text-label-large`，与设置页一致。
- 顶部状态条：`UP / 降级 / 异常`，异常条件见 §7。
- 刷新：页面可见 5s 拉一次；`document.hidden` 暂停。
- 空/错状态：`EmptyStateLoading` / `EmptyStateNetworkError`。

---

## 6. 后端改动

| 文件 | 改动 |
|---|---|
| `ServerMetricsController.kt`（新增） | `GET /api/v1/server/metrics`，`@PreAuthorize("hasRole('ADMIN')")` |
| `ServerMetricsService.kt`（新增） | 采样 + 环形缓冲 + 序列化 |
| `SecurityConfiguration.kt` | 沿用 `/api/**` 需认证 + 方法级 ADMIN（无需改） |
| 无迁移 | 不建表，纯内存 |

采样用 `@Scheduled(fixedDelay = 15000)`，需在配置类上开 `@EnableScheduling`（检查是否已开；Komga 已有任务调度，大概率已开）。

---

## 7. 异常判定与阈值

| 条件 | 级别 | 展示 |
|---|---|---|
| `diskFree < 10%` | 异常 | 顶部红条「磁盘剩余不足」 |
| `/content` stat 超时 | 降级 | 磁盘块显示 `—` + 黄三角 |
| `heapUsed / heapMax > 90%` | 降级 | JVM 块标黄 |
| `dlFailed / (dlFailed+dlDone) > 20%`（近 1h） | 降级 | 下载块标黄 |
| `scanRunning` 超过 6 小时 | 降级 | 库块提示「扫描可能卡住」 |
| 采样线程异常 | 降级 | 页面 banner「部分指标不可用」 |

---

## 8. 风险与规避

| 风险 | 规避 |
|---|---|
| FUSE `statvfs` 卡死拖垮采样线程 | 独立线程 + 2s 超时 + 5min 缓存，失败不重试 |
| `count(*)` 扫 417k 行 | 用 `pg_class.reltuples`（误差 ~1%），每天 04:00 精确校准一次写回缓存 |
| 采样与下载抢 CPU | 单线程、目标 <20ms、指数退避（连续失败拉长间隔） |
| 内存增长 | 240 点 × ~12 指标 × 8B ≈ 23KB，可忽略 |
| 泄露敏感信息 | 只返回数字，不返回路径/主机名/连接串/环境变量 |
| 多实例部署 | 页面只代表**当前实例**，多实例需 Prometheus（三期再说） |

---

## 9. 分期

| 期 | 内容 | 预估 |
|---|---|---|
| P1 | 采样器 + 四块数字（无图）+ 权限 + 空/错态 | 1 天 |
| P2 | sparkline（1h 趋势）+ 状态条阈值 | 0.5 天 |
| P3 | 24h 下载/新增统计 + 扫描状态 | 0.5 天 |
| P4（可选） | 接 Prometheus（`micrometer-registry-prometheus`）+ `/actuator/prometheus`，给 Grafana 用 | 0.5 天 |

---

## 10. 验收标准

1. 首屏数据 1s 内出现（ADMIN 登录态）。
2. `docker stats` 的 CPU/内存与页面数字误差 < 5%。
3. 把 `/content` 打挂（FUSE 无响应）时，页面 2s 内正常渲染，磁盘块显示 `—`。
4. 采样线程 CPU 占用 < 1%（`top -H` 观察 10 分钟）。
5. 非管理员访问 `/api/v1/server/metrics` 返回 403，菜单不显示入口。
6. 重启 Komga 后页面不报错（环形缓冲为空，显示「正在采样…」）。
