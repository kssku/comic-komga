# 身份 / 键契约表（2026-12-15）

跨表、跨工具、跨语言的身份约定。改任何一条之前，先看这里；`tools/contract-check.sh` 逐条对账。
约定：所有 relPath 都是**相对 `/content`** 的路径，含源站目录（如 `jm/series/500001-550000/519686/11.cbz`）。

| 键 | 定义 | 写入方 | 读取方 | 对账 |
|---|---|---|---|---|
| `book.id` | `SHA1(UTF-8(relPath))`（= 路径相对库根父目录；例 `jm/series/.../11.cbz`） | `Hasher.computePathHash`（FileSystemScanner 建书时） | Komga API、DB 主键、书 URL `/api/v1/books/{id}` | `contract-check.sh`：`book_id_hash_mismatch=0` |
| `book.url` | `file:/content/<relPath>`（**单斜杠**，非 `file:///`） | RegisterBookController / FileSystemScanner | 登记、元数据回填、上传器对账 | 前缀统一 `/content/` |
| `cover key` | `SHA256(relPath)[:16]`（hex，不含源站前缀外的任何变换） | `DownloadExecutor.writeCoverMirror`、`cover_backfill.py`、`backfill-covers2.py` | `LocalArtworkProvider` 读 `/covers/<key[:2]>/<key>.<ext>`；`cover_keys.k` | 文件路径 `<key[:2]>/<key>.jpg|png|webp` |
| `cover_tasks.cid` | `pica` = **work_id**（24 位 hex）；`jm`/`wnacg` = `volume_id` 或 `work_id`（数字串） | `cover_tasks.sql`（建表时）、`backfill-covers2.py`（pica 修正） | 取图端点 `/cover/{site}/{cid}` | `contract-check.sh`：`pica_cid_bad=0`、`jm_cid_bad=0` |
| `comic_meta.archive_file` | `site`=rel 首段；`layout`=`/oneshots/`→oneshots 否则 series；`work_id`=oneshot 文件名去扩展 / series 父目录名；`seq`=oneshot 1 / series `book.number`；`volume_id`=oneshot id / series 空（回填） | `ComicMetaWriter.record/recordArchive`、`V20261215040000` 迁移、RegisterBookController | 封面/标签/元数据回填工具、`comicIdForPath` | `contract-check.sh`：`books_no_archive <= 200`（已知残留 127） |
| `upload_state.rel` | 相对上传根的文件路径（**不含 `/content` 前缀**） | `uploader.py` | 上传器自用、`integrity_patrol.py` | `contract-check.sh`：`upload_done_missing=0`（含软删书） |
| `series.oneshot` | 路径含 `/oneshots/` | RegisterBookController / FileSystemScanner | 元数据两层镜像、分类 | `series_metadata` 与 `book_metadata` 的 title 一致（差异 19 空白） |
| `media.status` | `READY` 时 `page_count` = `count(media_page)`；`UNKNOWN` 不得有 page 行 | `BookLifecycle` / `analyze_books.py` | 阅读、封面、统计 | `ready_page_mismatch=0`、`unknown_with_pages=0` |
| `download_job` 状态 | `FinishedAt` 非空当且仅当已完成态；`done+failed <= pages` | `DownloadQueue/Executor`、迁移 | 队列页、dispatcher | 5 条历史 Failed 字段一致 |

## 已知残留（2026-12-15）

- `books_no_archive` = 127：126 个 `(site,work_id,seq)` 撞已有归档 + 1 重复键（不阻塞）
- `upload_done_missing` = 0（含 2 条软删书，不算断链）
- 单行本两层 title 差异 19（空白/全角空格差异）

## 维护规则

1. 新增跨表/跨工具的键或 hash，先加到这里，再加 `contract-check.sh` 一条 check。
2. 改键的语义（例如封面 key 长度、pica cid 口径）必须同步改这条表 + 校验 + 相关脚本。
3. 每次发布后先跑 `tools/smoke.sh`，再跑 `tools/contract-check.sh`。

---

## 单一写入者地图（内部不打架，2026-12-15）

| 状态 / 表 | 唯一写者 | 其他角色 | 冲突防护 |
|---|---|---|---|
| `media` / `media_page` | Komga `BookLifecycle`（按需/任务分析） | `analyze_books.py` 批量快路径 | 只在 `status='UNKNOWN'` 时 UPDATE（Komga 已 READY 的绝不覆盖）；`media_page` ON CONFLICT DO NOTHING |
| `/covers/<key>` 文件 | 内容寻址镜像：`DownloadExecutor.writeCoverMirror`（.part + ATOMIC_MOVE）与 `backfill-covers2.py`（.part + os.replace）**两者都以原子替换写同一个 key 文件** | `LocalArtworkProvider` 只读 | 内容寻址 + 原子替换，最后写者胜；不会被写半张图 |
| `cover_keys` / `cover_tasks` | 仅 `backfill-covers2.py`（claim 行 + 批量写入） | 其他脚本只查 | `UPDATE ... RETURNING ... FOR UPDATE SKIP LOCKED` 抢任务；**重建 `cover_tasks`（drop/create）前必须停池**，否则 `claimed` 行丢失 |
| `comic_meta.archive_file / work / volume` | `ComicMetaWriter`（Kotlin）+ 迁移 `V20261215040000` | 封面/标签工具只读 | `existsPath` 防覆盖已有真实 `volume_id`；`ON CONFLICT DO NOTHING` |
| `series_metadata_tag` | Komga 元数据编辑；`backfill-tags2.py` 只处理 `tag_tasks` 里 `state='new'` 的 | 只读 | 冲突 `ON CONFLICT DO NOTHING`；回填期间别重跑 `tag_tasks.sql` |
| `book_metadata` / `series_metadata` 标题 | Komga 编辑 + `OneShotMetadataLifecycle`（两层镜像）；回填脚本只在**占位**（`title = book.name`）时写 | 只读 | 写前判占位 |
| `download_job` | Komga `DownloadQueue` / `DownloadExecutor` | 只读 | 状态机 CHECK 约束 |
| `upload_state.sqlite` | `uploader.py`（单实例 systemd） | 只读 | `rel` 主键 |
| 书库登记（book / series） | `RegisterBookController`（uploader / 脚本都走它） | 无脚本直插 book | 幂等（`existed` 返回） |

### 三条硬规则

1. **一个状态一个写者**；需要第二个写者时，必须同时加条件/冲突保护，并把这条写进上表。
2. **批量回填不得覆盖业务服务刚写的行**：`AND status='UNKNOWN'` / `ON CONFLICT DO NOTHING` / `existsPath`。
3. **任务表重建前先停池子**：`pkill -f cover-pool.sh` + 复位 `claimed`；否则 worker 拿着的 `id` 没了。

### 已知的两处「多写者」与处置

- `media`：Kotlin 分析 vs `analyze_books.py` → 已加 `AND status='UNKNOWN'`（2026-12-15）。
- 封面文件：Kotlin 首图镜像 vs Python 源站封面 → **内容寻址 + 原子替换**，属允许的幂等覆盖；若想彻底单写者，可在封面回填结束后停用 Python 写并只让 Kotlin 生成（待定）。
