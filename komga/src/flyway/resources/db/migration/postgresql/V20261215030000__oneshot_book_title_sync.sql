-- 2026-12-15 数据逻辑修复：单行本书层标题同步
-- 背景：tools/backfill-oneshot-titles.py 只更新 series_metadata.title / title_sort，
-- 没写 book_metadata，导致 10,777 本单行本 book 层 title 仍是占位 name（数字/id）。
-- OneShotMetadataLifecycle 的镜像方向是 series -> book，这里一次性补齐（只动占位行）。
UPDATE book_metadata bm
SET title = sm.title
FROM book b
JOIN series_metadata sm ON sm.series_id = b.series_id
WHERE bm.book_id = b.id
  AND b.deleted_date IS NULL
  AND b.oneshot
  AND bm.title = b.name
  AND sm.title <> bm.title;
