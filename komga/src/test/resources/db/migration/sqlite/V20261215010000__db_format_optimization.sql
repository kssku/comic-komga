-- 2026-12-15 数据库格式/类型优化（SQLite 同步，运行库是 PG，这里保持 schema 一致）
DELETE FROM BOOK_METADATA_TAG
WHERE rowid NOT IN (
  SELECT MIN(rowid) FROM BOOK_METADATA_TAG GROUP BY BOOK_ID, lower(TAG)
);

DROP INDEX IF EXISTS idx__book_metadata_tag__book_id;
CREATE UNIQUE INDEX uk_book_metadata_tag_ci ON BOOK_METADATA_TAG (BOOK_ID, lower(TAG));

DROP INDEX IF EXISTS idx__series_metadata_tag__series_id;
DROP INDEX IF EXISTS idx__book_metadata_author__book_id;

CREATE INDEX idx__authentication_activity__date_time ON AUTHENTICATION_ACTIVITY (DATE_TIME);
