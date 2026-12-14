-- 2026-12-15 回填 comic_meta：12-14 批量登记的 10.6 万本缺 work / archive_file
-- 只补「归档存在」与 work 身份（title 用 series_metadata，后续 SeriesMetaBackfill 可再补）：
--  - oneshot: work_id = volume_id = 漫画 id, seq = 1, layout = oneshots
--  - series : work_id = 系列目录名, seq = 卷号, volume_id 留空（登记路径没有源站章节 id）
-- 已有行不改（ON CONFLICT DO NOTHING）；(site,work_id,seq) 撞已有归档的少量卷跳过

-- 1) work（先做：做完 archive_file 插入后 miss 条件就会变空）
WITH miss AS (
  SELECT b.id AS book_id,
         b.series_id,
         substring(b.url from '^file:/content/(.*)$') AS rel
  FROM book b
  WHERE b.deleted_date IS NULL
    AND b.url ~ '^file:/content/(jm|pica|wnacg)/'
    AND NOT EXISTS (
      SELECT 1 FROM comic_meta.archive_file a
      WHERE a.rel_path = substring(b.url from '^file:/content/(.*)$')
    )
),
k AS (
  SELECT DISTINCT ON (site, work_id) site, work_id, title
  FROM (
    SELECT split_part(m.rel, '/', 1) AS site,
           CASE WHEN m.rel LIKE '%/oneshots/%'
                THEN regexp_replace(m.rel, '^.*/([^/]+)\.cbz$', '\1')
                ELSE reverse(split_part(reverse(m.rel), '/', 2))
           END AS work_id,
           COALESCE(sm.title, '') AS title
    FROM miss m
    LEFT JOIN series_metadata sm ON sm.series_id = m.series_id
  ) t
  ORDER BY site, work_id, title
)
INSERT INTO comic_meta.work (site, work_id, title, updated_at)
SELECT site, work_id, title, now() FROM k WHERE work_id <> ''
ON CONFLICT (site, work_id) DO NOTHING;

-- 2) archive_file
WITH miss AS (
  SELECT b.number,
         b.file_size,
         substring(b.url from '^file:/content/(.*)$') AS rel
  FROM book b
  WHERE b.deleted_date IS NULL
    AND b.url ~ '^file:/content/(jm|pica|wnacg)/'
    AND NOT EXISTS (
      SELECT 1 FROM comic_meta.archive_file a
      WHERE a.rel_path = substring(b.url from '^file:/content/(.*)$')
    )
),
k AS (
  SELECT split_part(m.rel, '/', 1) AS site,
         CASE WHEN m.rel LIKE '%/oneshots/%' THEN 'oneshots' ELSE 'series' END AS layout,
         CASE WHEN m.rel LIKE '%/oneshots/%'
              THEN regexp_replace(m.rel, '^.*/([^/]+)\.cbz$', '\1')
              ELSE reverse(split_part(reverse(m.rel), '/', 2))
         END AS work_id,
         CASE WHEN m.rel LIKE '%/oneshots/%' THEN 1 ELSE m.number END AS seq,
         CASE WHEN m.rel LIKE '%/oneshots/%'
              THEN regexp_replace(m.rel, '^.*/([^/]+)\.cbz$', '\1')
              ELSE NULL
         END AS volume_id,
         m.rel,
         m.file_size
  FROM miss m
)
INSERT INTO comic_meta.archive_file (site, work_id, volume_id, seq, layout, rel_path, bytes, updated_at)
SELECT k.site, k.work_id, k.volume_id, k.seq, k.layout, k.rel, k.file_size, now()
FROM k
WHERE k.work_id <> '' AND k.seq > 0
ON CONFLICT (site, work_id, seq) DO NOTHING;
