# Komga 数据库结构

> 生成时间：2026-12-15 00:2x ｜ 库：`komga_pgtest`（主库）+ `komga_tasks`（任务）+ `komga_sessions`（会话）

## 0. 三个库

| 库 | 大小 | 用途 |
|---|---|---|
| komga_pgtest | 3442 MB | 主库：库/系列/书/媒体/元数据/下载队列/comic_meta 元数据仓 |
| komga_sessions | 1398 MB | Spring Session，登录态与 API key 会话 |
| komga_tasks | 8559 kB | 任务队列（扫描、分析、哈希、元数据刷新） |
| postgres | 7599 kB | 维护库（无业务表） |

## 1. 表总览（按行数）

| # | schema | 表 | 行数(估) | 大小 |
|---|---|---|---|---|
| 1 | comic_meta | `work_tag` | 1,639,185 | 213 MB |
| 2 | comic_meta | `archive_file` | 410,915 | 155 MB |
| 3 | comic_meta | `volume` | 335,091 | 90 MB |
| 4 | comic_meta | `archive_state` | 335,000 | 44 MB |
| 5 | comic_meta | `work` | 282,466 | 174 MB |
| 6 | comic_meta | `tag` | 146,463 | 21 MB |
| 7 | comic_meta | `backup_tag_merges_20261208` | 33,886 | 3304 kB |
| 8 | comic_meta | `category` | -1 | 24 kB |
| 9 | comic_meta | `source` | -1 | 32 kB |
| 10 | comic_meta | `volume_category` | -1 | 16 kB |
| 11 | public | `authentication_activity` | 3,793,817 | 463 MB |
| 12 | public | `book_metadata_tag` | 2,851,048 | 277 MB |
| 13 | public | `series_metadata_tag` | 1,797,874 | 257 MB |
| 14 | public | `cover_keys` | 729,083 | 66 MB |
| 15 | public | `media_page` | 596,016 | 132 MB |
| 16 | public | `book_metadata` | 555,328 | 165 MB |
| 17 | public | `book` | 532,524 | 269 MB |
| 18 | public | `media` | 525,247 | 123 MB |
| 19 | public | `book_metadata_author` | 479,966 | 128 MB |
| 20 | public | `series` | 358,790 | 285 MB |
| 21 | public | `series_metadata` | 345,159 | 315 MB |
| 22 | public | `book_metadata_aggregation` | 335,328 | 32 MB |
| 23 | public | `meta_tasks` | 335,093 | 97 MB |
| 24 | public | `form_crawl` | 204,935 | 27 MB |
| 25 | public | `backup_tag_merges_20261208` | 144,818 | 10 MB |
| 26 | public | `book_metadata_aggregation_tag` | 93,540 | 7408 kB |
| 27 | public | `series_metadata_genre` | 42,592 | 12 MB |
| 28 | public | `tag_tasks` | 26,766 | 5848 kB |
| 29 | public | `cover_tasks` | 7,920 | 3432 kB |
| 30 | public | `media_file` | 462 | 216 kB |
| 31 | public | `read_progress` | 119 | 128 kB |
| 32 | public | `read_progress_series` | 99 | 88 kB |
| 33 | public | `flyway_schema_history` | 94 | 88 kB |
| 34 | public | `user_role` | 10 | 32 kB |
| 35 | public | `announcements_read` | 7 | 32 kB |
| 36 | public | `server_settings` | 6 | 32 kB |
| 37 | public | `download_job` | 5 | 592 kB |
| 38 | public | `library_exclusions` | 3 | 32 kB |
| 39 | public | `library` | 3 | 32 kB |
| 40 | public | `thumbnail_book` | 3 | 184 kB |
| 41 | public | `USER` | 2 | 48 kB |
| 42 | public | `collection_series` | -1 | 24 kB |
| 43 | public | `collection` | -1 | 16 kB |
| 44 | public | `sidecar` | -1 | 16 kB |
| 45 | public | `user_library_sharing` | -1 | 24 kB |
| 46 | public | `series_metadata_link` | -1 | 16 kB |
| 47 | public | `series_metadata_sharing` | -1 | 16 kB |
| 48 | public | `thumbnail_series` | -1 | 24 kB |
| 49 | public | `thumbnail_collection` | -1 | 24 kB |
| 50 | public | `thumbnail_readlist` | -1 | 24 kB |
| 51 | public | `book_metadata_link` | -1 | 16 kB |
| 52 | public | `historical_event` | -1 | 16 kB |
| 53 | public | `historical_event_properties` | -1 | 16 kB |
| 54 | public | `user_sharing` | -1 | 24 kB |
| 55 | public | `series_metadata_alternate_title` | -1 | 16 kB |
| 56 | public | `page_hash` | -1 | 16 kB |
| 57 | public | `page_hash_thumbnail` | -1 | 16 kB |
| 58 | public | `readlist_book` | -1 | 24 kB |
| 59 | public | `readlist` | -1 | 16 kB |
| 60 | public | `client_settings_user` | -1 | 24 kB |
| 61 | public | `user_api_key` | -1 | 64 kB |
| 62 | public | `sync_point` | -1 | 24 kB |
| 63 | public | `sync_point_book_removed_synced` | -1 | 16 kB |
| 64 | public | `sync_point_book` | -1 | 16 kB |
| 65 | public | `sync_point_readlist` | -1 | 16 kB |
| 66 | public | `sync_point_readlist_book` | -1 | 16 kB |
| 67 | public | `client_settings_global` | -1 | 16 kB |
| 68 | public | `sync_point_readlist_removed_synced` | -1 | 16 kB |
| 69 | public | `book_metadata_aggregation_author` | -1 | 16 kB |
| 70 | public | `book_projection` | -1 | 16 kB |
| 71 | public | `book_metadata_notable_entities` | -1 | 16 kB |
| 72 | public | `book_metadata_aggregation_notable_entities` | -1 | 16 kB |

## 2. 核心关系（ER）

```mermaid
erDiagram
  library ||--o{ series : 拥有
  series ||--|| series_metadata : 元数据
  series ||--o{ book : 包含
  book ||--|| book_metadata : 元数据
  book ||--|| media : 媒体
  media ||--o{ media_page : 页
  book ||--o{ book_metadata_author : 作者
  book ||--o{ read_progress : 进度
  series_metadata ||--o{ series_metadata_tag : 标签
  series_metadata ||--o{ series_metadata_genre : 分类
  comic_meta.work ||--o{ comic_meta.volume : 卷
  comic_meta.volume ||--o{ comic_meta.archive_file : 实体文件
  comic_meta.work ||--o{ comic_meta.work_tag : 标签
```

## 3. 核心表字段

### `library`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| id | character varying | NO |  |
| created_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| last_modified_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| name | character varying | NO |  |
| root | character varying | NO |  |
| import_comicinfo_book | boolean | NO | true |
| import_comicinfo_series | boolean | NO | true |
| import_comicinfo_collection | boolean | NO | true |
| import_epub_book | boolean | NO | true |
| import_epub_series | boolean | NO | true |
| scan_force_modified_time | boolean | NO | false |
| scan_startup | boolean | NO | false |
| import_local_artwork | boolean | NO | true |
| import_comicinfo_readlist | boolean | NO | true |
| import_barcode_isbn | boolean | NO | true |
| convert_to_cbz | boolean | NO | false |
| repair_extensions | boolean | NO | false |
| empty_trash_after_scan | boolean | NO | false |
| import_mylar_series | boolean | NO | true |
| series_cover | character varying | NO | 'FIRST'::character varying |
| unavailable_date | timestamp without time zone | YES |  |
| hash_files | boolean | NO | true |
| hash_pages | boolean | NO | false |
| analyze_dimensions | boolean | NO | true |
| import_comicinfo_series_append_volume | boolean | NO | true |
| oneshots_directory | character varying | YES |  |
| scan_cbx | boolean | NO | true |
| scan_pdf | boolean | NO | true |
| scan_epub | boolean | NO | true |
| scan_interval | character varying | NO | 'EVERY_6H'::character varying |
| hash_koreader | boolean | NO | false |
| import_comicinfo_external_xml | boolean | NO | false |

### `series`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| id | character varying | NO |  |
| created_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| last_modified_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| file_last_modified | timestamp without time zone | NO |  |
| name | character varying | NO |  |
| url | character varying | NO |  |
| library_id | character varying | NO |  |
| book_count | integer | NO | 0 |
| deleted_date | timestamp without time zone | YES |  |
| oneshot | boolean | NO | false |

### `book`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| id | character varying | NO |  |
| created_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| last_modified_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| file_last_modified | timestamp without time zone | NO |  |
| name | character varying | NO |  |
| url | character varying | NO |  |
| series_id | character varying | NO |  |
| file_size | bigint | NO | 0 |
| number | integer | NO | 0 |
| library_id | character varying | NO |  |
| file_hash | character varying | NO | ''::character varying |
| deleted_date | timestamp without time zone | YES |  |
| oneshot | boolean | NO | false |
| file_hash_koreader | character varying | NO | ''::character varying |

### `media`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| media_type | character varying | YES |  |
| status | character varying | NO |  |
| created_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| last_modified_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| comment | character varying | YES |  |
| book_id | character varying | NO |  |
| page_count | integer | NO | 0 |
| extension_class | character varying | YES |  |
| _unused | character varying | YES |  |
| extension_value_blob | bytea | YES |  |
| epub_divina_compatible | boolean | NO | false |
| epub_is_kepub | boolean | NO | false |

### `media_page`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| file_name | character varying | NO |  |
| media_type | character varying | NO |  |
| number | integer | NO |  |
| book_id | character varying | NO |  |
| width | integer | YES |  |
| height | integer | YES |  |
| file_hash | character varying | NO | ''::character varying |
| file_size | bigint | YES |  |

### `series_metadata`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| created_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| last_modified_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| status | character varying | NO |  |
| status_lock | boolean | NO | false |
| title | character varying | NO |  |
| title_lock | boolean | NO | false |
| title_sort | character varying | NO |  |
| title_sort_lock | boolean | NO | false |
| series_id | character varying | NO |  |
| publisher | character varying | NO | ''::character varying |
| publisher_lock | boolean | NO | false |
| reading_direction | character varying | YES |  |
| reading_direction_lock | boolean | NO | false |
| age_rating | integer | YES |  |
| age_rating_lock | boolean | NO | false |
| summary | character varying | NO | ''::character varying |
| summary_lock | boolean | NO | false |
| language | character varying | NO | ''::character varying |
| language_lock | boolean | NO | false |
| genres_lock | boolean | NO | false |
| tags_lock | boolean | NO | false |
| total_book_count | integer | YES |  |
| total_book_count_lock | boolean | NO | false |
| sharing_labels_lock | boolean | NO | false |
| links_lock | boolean | NO | false |
| alternate_titles_lock | boolean | NO | false |

### `book_metadata`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| created_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| last_modified_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| number | character varying | NO |  |
| number_lock | boolean | NO | false |
| number_sort | real | NO |  |
| number_sort_lock | boolean | NO | false |
| release_date | date | YES |  |
| release_date_lock | boolean | NO | false |
| summary | character varying | NO | ''::character varying |
| summary_lock | boolean | NO | false |
| title | character varying | NO |  |
| title_lock | boolean | NO | false |
| authors_lock | boolean | NO | false |
| tags_lock | boolean | NO | false |
| book_id | character varying | NO |  |
| isbn | character varying | NO | ''::character varying |
| isbn_lock | boolean | NO | false |
| links_lock | boolean | NO | false |
| notable_entities_lock | boolean | NO | false |

### `book_metadata_author`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| name | character varying | NO |  |
| role | character varying | NO |  |
| book_id | character varying | NO |  |

### `series_metadata_tag`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| tag | character varying | NO |  |
| series_id | character varying | NO |  |

### `read_progress`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| book_id | character varying | NO |  |
| user_id | character varying | NO |  |
| created_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| last_modified_date | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| page | integer | NO |  |
| completed | boolean | NO |  |
| read_date | timestamp without time zone | YES | CURRENT_TIMESTAMP |
| device_id | character varying | YES | ''::character varying |
| device_name | character varying | YES | ''::character varying |
| locator | bytea | YES |  |

### `download_job`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| id | character varying | NO |  |
| kind | character varying | NO |  |
| source_id | character varying | NO |  |
| target_id | character varying | NO |  |
| chapter_id | character varying | YES |  |
| state | character varying | NO |  |
| message | text | YES |  |
| pages | integer | NO | 0 |
| bytes | bigint | NO | 0 |
| path | text | YES |  |
| created_at | timestamp without time zone | NO | CURRENT_TIMESTAMP |
| started_at | timestamp without time zone | YES |  |
| finished_at | timestamp without time zone | YES |  |
| done_pages | integer | NO | 0 |
| failed_pages | integer | NO | 0 |
| page_states | text | YES |  |
| error_kind | character varying | YES |  |
| title | character varying | YES |  |

### `comic_meta.work`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| site | text | NO |  |
| work_id | text | NO |  |
| title | text | YES |  |
| title_sort | text | YES |  |
| summary | text | YES |  |
| cover | text | YES |  |
| source_url | text | YES |  |
| author | text | YES |  |
| status | text | YES |  |
| volume_count | integer | YES |  |
| pub_date | date | YES |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

### `comic_meta.volume`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| site | text | NO |  |
| volume_id | text | NO |  |
| work_id | text | NO |  |
| seq | integer | NO | 1 |
| title | text | YES |  |
| page_count | integer | YES |  |
| source_url | text | YES |  |
| layout | text | NO |  |
| created_at | timestamp with time zone | NO | now() |
| updated_at | timestamp with time zone | NO | now() |

### `comic_meta.archive_file`

| 列 | 类型 | 可空 | 默认 |
|---|---|---|---|
| site | text | NO |  |
| work_id | text | NO |  |
| volume_id | text | YES |  |
| seq | integer | NO | 1 |
| layout | text | NO |  |
| bucket | text | YES |  |
| bucket_year | integer | YES |  |
| rel_path | text | NO |  |
| bytes | bigint | YES |  |
| updated_at | timestamp with time zone | NO | now() |

## 4. 外键

- `comic_meta.volume` → FOREIGN KEY (site, work_id) REFERENCES comic_meta.work(site, work_id) ON DELETE CASCADE
- `comic_meta.volume_category` → FOREIGN KEY (category_id) REFERENCES comic_meta.category(id) ON DELETE CASCADE
- `comic_meta.volume_category` → FOREIGN KEY (site, volume_id) REFERENCES comic_meta.volume(site, volume_id) ON DELETE CASCADE
- `comic_meta.work` → FOREIGN KEY (site) REFERENCES comic_meta.source(site)
- `comic_meta.work_tag` → FOREIGN KEY (site, work_id) REFERENCES comic_meta.work(site, work_id) ON DELETE CASCADE
- `comic_meta.work_tag` → FOREIGN KEY (tag_id) REFERENCES comic_meta.tag(id) ON DELETE CASCADE
- `public.announcements_read` → FOREIGN KEY (user_id) REFERENCES "USER"(id)
- `public.authentication_activity` → FOREIGN KEY (user_id) REFERENCES "USER"(id)
- `public.book` → FOREIGN KEY (library_id) REFERENCES library(id)
- `public.book` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.book_metadata` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.book_metadata_aggregation` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.book_metadata_aggregation_author` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.book_metadata_aggregation_notable_entities` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.book_metadata_aggregation_tag` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.book_metadata_author` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.book_metadata_link` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.book_metadata_notable_entities` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.book_metadata_tag` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.book_projection` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.client_settings_user` → FOREIGN KEY (user_id) REFERENCES "USER"(id)
- `public.collection_series` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.collection_series` → FOREIGN KEY (collection_id) REFERENCES collection(id)
- `public.historical_event_properties` → FOREIGN KEY (id) REFERENCES historical_event(id)
- `public.library_exclusions` → FOREIGN KEY (library_id) REFERENCES library(id)
- `public.media` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.media_file` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.media_page` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.read_progress` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.read_progress` → FOREIGN KEY (user_id) REFERENCES "USER"(id)
- `public.read_progress_series` → FOREIGN KEY (user_id) REFERENCES "USER"(id)
- `public.read_progress_series` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.readlist_book` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.readlist_book` → FOREIGN KEY (readlist_id) REFERENCES readlist(id)
- `public.series` → FOREIGN KEY (library_id) REFERENCES library(id)
- `public.series_metadata_alternate_title` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.series_metadata_genre` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.series_metadata_link` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.series_metadata_sharing` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.sync_point` → FOREIGN KEY (user_id) REFERENCES "USER"(id)
- `public.sync_point_book` → FOREIGN KEY (sync_point_id) REFERENCES sync_point(id)
- `public.sync_point_book_removed_synced` → FOREIGN KEY (sync_point_id) REFERENCES sync_point(id)
- `public.sync_point_readlist` → FOREIGN KEY (sync_point_id) REFERENCES sync_point(id)
- `public.sync_point_readlist_book` → FOREIGN KEY (sync_point_id) REFERENCES sync_point(id)
- `public.sync_point_readlist_removed_synced` → FOREIGN KEY (sync_point_id) REFERENCES sync_point(id)
- `public.thumbnail_book` → FOREIGN KEY (book_id) REFERENCES book(id)
- `public.thumbnail_collection` → FOREIGN KEY (collection_id) REFERENCES collection(id)
- `public.thumbnail_readlist` → FOREIGN KEY (readlist_id) REFERENCES readlist(id)
- `public.thumbnail_series` → FOREIGN KEY (series_id) REFERENCES series(id)
- `public.user_api_key` → FOREIGN KEY (user_id) REFERENCES "USER"(id)
- `public.user_library_sharing` → FOREIGN KEY (library_id) REFERENCES library(id)
- `public.user_library_sharing` → FOREIGN KEY (user_id) REFERENCES "USER"(id)
- `public.user_role` → FOREIGN KEY (user_id) REFERENCES "USER"(id)
- `public.user_sharing` → FOREIGN KEY (user_id) REFERENCES "USER"(id)