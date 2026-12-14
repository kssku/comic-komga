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
