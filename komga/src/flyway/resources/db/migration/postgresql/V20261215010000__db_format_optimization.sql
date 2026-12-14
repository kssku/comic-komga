-- 2026-12-15 数据库格式/类型优化（PG）
-- 背景：book_metadata_tag 被整表双写产生 142 万重复行；系列/作者表有被唯一索引前缀覆盖的冗余索引；
--       authentication_activity 每日按 date_time 清理但没有索引；download_job.title 512 长度会截断长书名。

-- 1) book_metadata_tag：去除完全重复（每个 (book_id, lower(tag)) 保留 1 条）
DELETE FROM book_metadata_tag
WHERE ctid IN (
  SELECT ctid FROM (
    SELECT ctid, row_number() OVER (PARTITION BY book_id, lower(tag) ORDER BY tag) rn
    FROM book_metadata_tag
  ) t WHERE rn > 1
);

-- 2) 与 series 对齐：大小写不敏感的 (book_id, lower(tag)) 唯一索引
--    前缀 (book_id) 同时覆盖按书查询，原 idx__book_metadata_tag__book_id 冗余
DROP INDEX IF EXISTS idx__book_metadata_tag__book_id;
CREATE UNIQUE INDEX uk_book_metadata_tag_ci ON book_metadata_tag (book_id, lower(tag));

-- 3) 冗余索引：被唯一索引前缀覆盖
DROP INDEX IF EXISTS idx__series_metadata_tag__series_id;
DROP INDEX IF EXISTS idx__book_metadata_author__book_id;

-- 4) authentication_activity 每日 cleanup 按 date_time 删除，补索引
CREATE INDEX idx__authentication_activity__date_time ON authentication_activity (date_time);

-- 5) download_job.title：书名长度不再受 varchar(512) 限制
ALTER TABLE download_job ALTER COLUMN title TYPE text;

-- 6) download_job.state 取值约束（DownloadQueue.State 枚举）
ALTER TABLE download_job ADD CONSTRAINT ck_download_job_state
  CHECK (state IN ('Queued', 'Running', 'Done', 'Failed', 'Cancelled'));
