-- 把「数字 / 十六进制」系列标题替换为统一模型里的真标题（跳过锁定行）
WITH m AS (
  SELECT s.id AS series_id,
         COALESCE(NULLIF(btrim(w.title), ''), NULLIF(btrim(v.title), '')) AS title
    FROM series s
    JOIN comic_meta.archive_file a ON a.rel_path = substring(s.url from '/content/(.*)$')
    JOIN comic_meta.work w ON w.site = a.site AND w.work_id = a.work_id
    LEFT JOIN comic_meta.volume v ON v.site = a.site AND v.volume_id = COALESCE(a.volume_id, a.work_id)
   WHERE s.deleted_date IS NULL
)
UPDATE series_metadata sm
   SET title = m.title,
       title_sort = m.title,
       last_modified_date = now()
  FROM m
 WHERE sm.series_id = m.series_id
   AND sm.title_lock = false
   AND sm.title ~ '^[0-9a-fA-F]{1,32}$'
   AND m.title IS NOT NULL;

SELECT 'updated_series' AS t, count(*) FROM series_metadata WHERE last_modified_date > now() - interval '2 minutes';
