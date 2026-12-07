# 统一元数据模型（comic_meta v2）

> 目标：**一个库、一套表、三个源**。与 Komga 的 `SERIES / BOOK` 模型一一对应，
> 保持「零 I/O」——所有查询只看本地 PG，永不打开压缩包。

## 1. 为什么要重做

现状是「一个源一套前缀表」（`wnacg_* / jm_* / pica_*`），三套表结构几乎相同却各存一份，
真正的问题在**粒度与键口径**：

| 源 | 作品（系列）键 | 卷（书）键 | 归档映射 |
|---|---|---|---|
| wnacg | 系列 id（数字） | **章节 id**（157152） | `archive_file` 用**系列 id** + seq |
| jm | album id（hash） | episode id（数字） | `archive_file` 用 album id + seq |
| pica | comic id（24 hex） | 与作品同 id（单卷） | `archive_file` 用 comic id |

后果：

- 同一本书在「作品表」和「归档表」里是两个键，谁也对不上（wnacg 系列标题查不到就是这个）；
- 标签挂在工作上（`{site}_work_tags`），分类挂在卷上（`{site}_volume_categories`），语义不统一；
- 每加一个源就要复制一套表 + 一套 SQL；
- 与 Komga 的 `SERIES / BOOK` 没有稳定外键，只能靠解析 URL。

## 2. 设计原则

1. **单库单 schema**：`komga_pgtest.comic_meta`，与 Komga 主库同库同实例（备份一次全带走）。
2. **两实体 + 一映射**：`work`（系列级）、`volume`（书级）、`archive_file`（路径 ↔ 键）。
3. **site 作为列，不是表前缀**：加源只加一行 `source`，不加表。
4. **键由站点原生 id 决定**：`work_id` / `volume_id` 就是站点 id，不做哈希、不做重编号。
5. **与 Komga 对齐**：`work` ↔ `SERIES`，`volume` ↔ `BOOK`，映射关系由路径解析得出（见 §5）。

## 3. 实体关系

```
source 1 ──< work 1 ──< volume
                │           │
                ├─< work_tag ──< tag
                └─< volume_category ──< category
                            │
                     archive_file (site, volume_id, seq) → rel_path
                     archive_state (site, volume_id) → pending/done/failed
```

- `work`：一部作品（可能多卷），持有标题、简介、封面、作者、状态。
- `volume`：一卷/一话，持有 `work_id`、`seq`、标题、页数、布局。
- 单行本：`work` 与 `volume` 同 id、`volume.seq = 1`、`layout = 'oneshots'`。

## 4. DDL

见 `deploy/sql/comic_meta-unified.sql`（可直接执行，幂等）。

核心约束：

- `work PK (site, work_id)`
- `volume PK (site, volume_id)`，`FK (site, work_id)`，`INDEX (site, work_id, seq)`
- `archive_file PK (site, volume_id, seq)`，`UNIQUE (site, rel_path)`
- `archive_state PK (site, volume_id)`

## 5. 路径 → 键的解析规则（零 I/O）

所有键都从**相对路径**推导，规则固定：

```
<site>/oneshots/<bucket>/<id>.cbz
   → work_id = volume_id = <id>，seq = 1，layout = oneshots

<site>/series/<bucket>/<work_id>/<seq>.cbz
   → work_id = <work_id>，seq = <seq>，layout = series
   → volume_id 由 archive_file 反查（同一 rel_path 的那一行）
```

`archive_file.rel_path` 是唯一权威：写库时由下载器写入，Komga 读时用
`rel_path → (site, volume_id)` 还原，**不再猜文件名/目录名**。

## 6. 三源映射（迁移规则）

| 统一字段 | wnacg | jm | pica |
|---|---|---|---|
| `work.work_id` | 系列 id；单行本=漫画 id | album id | comic id |
| `work.title` | `detail(seriesId).title` | `jm_works.title` | `pica_works.title` |
| `volume.volume_id` | 章节 id；单行本=漫画 id | episode id | comic id |
| `volume.seq` | 章节序号 | `chapter_index` | 1 |
| `volume.title` | 章节标题 | `jm_volumes.title` | 卷标题 |
| 标签 | 工作级 | 工作级（`jm_works.tag_names` 亦可用） | 工作级 |

## 7. 与 Komga 的对接

- `SERIES.url = file:/content/{site}/series/{bucket}/{work_id}/` → 解析出 `(site, work_id)`
- `BOOK.url` → `rel_path` → `archive_file` → `(site, volume_id)` → `volume` / `work`
- 元数据 provider 只做两件事：
  1. 书级：`archive_file` 查 `volume_id` → `volume.title`（多卷默认保留卷号，不覆盖）
  2. 系列级：`work.title` → `series_metadata.title`
- 标签：`work_tag` 聚合后写入 `series_metadata.tags`；卷级分类写 `book_metadata.tags`（可选）

## 8. 迁移步骤

| 阶段 | 动作 | 回滚 |
|---|---|---|
| 0 | 建 schema + 空表（不影响现有读取） | `DROP SCHEMA comic_meta CASCADE` |
| 1 | 双写：下载器/爬虫同时写旧前缀表与统一表 | 关闭双写开关 |
| 2 | 回填：按 §6 规则从三套前缀表 + `archive_file` 生成 work/volume | 清空统一表重来 |
| 3 | 切换读取：provider 改查统一表，旧表只读 | 切回旧查询（配置开关） |

当前状态（2026-12-07）：阶段 0 ✅、阶段 2 ✅、阶段 3 ✅ 已执行，旧库已下线。

ETL 结果：work 335,088 / volume 335,088 / archive_file 410,915 / archive_state 335,000
标题覆盖：jm 42,037/42,125、pica 130,158/130,158、wnacg 162,788/162,805。
收尾结果：
- archive_file 覆盖 414,828/414,830 本书（从 Komga BOOK 表回填，零 FUSE I/O）
- 标签迁移：tag 146,463 / work_tag 1,515,202（旧 id → 新 id 映射）
- 页数回填：292,724 卷（从 MEDIA 表）
- 清理：komga_meta 已备份（312M）后删除，FDW/legacy schema 已移除
- 中间态：wnacg 多卷的章节级键由 tools/backfill-series-titles.py 补齐

## 9. 验收

- [ ] 任一本书：`rel_path → volume_id → work.title` 一条 SQL 命中
- [ ] 系列页标题 = `work.title`（不是目录名）
- [ ] 新增源：只插 `source` 一行 + 实现 DownloadSource，不动表结构
- [ ] `pg_dumpall` 单次备份覆盖全部元数据
