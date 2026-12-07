-- 从 Komga 的 BOOK 表回填 archive_file（零 FUSE I/O）
INSERT INTO comic_meta.archive_file (site, work_id, volume_id, seq, layout, bucket, rel_path, bytes)
SELECT site, work_id,
       CASE WHEN layout = 'oneshots' THEN work_id ELSE NULL END,
       seq, layout, bucket, rel_path, bytes
  FROM (
    SELECT
      split_part(rel, '/', 1) AS site,
      split_part(rel, '/', 2) AS layout,
      split_part(rel, '/', 3) AS bucket,
      CASE WHEN split_part(rel, '/', 2) = 'series'
           THEN split_part(rel, '/', 4)
           ELSE regexp_replace(split_part(rel, '/', 5), '\.cbz$', '', 'i')
      END AS work_id,
      CASE WHEN split_part(rel, '/', 2) = 'series'
           THEN COALESCE(NULLIF(regexp_replace(split_part(rel, '/', 5), '\D', '', 'g'), '')::int, 1)
           ELSE 1
      END AS seq,
      rel AS rel_path, bytes
      FROM (
        SELECT substring(url from '/content/(.*)$') AS rel, file_size AS bytes
          FROM book WHERE url LIKE 'file:/content/%'
      ) b
  ) t
 WHERE site IN ('wnacg', 'jm', 'pica')
   AND layout IN ('oneshots', 'series')
ON CONFLICT DO NOTHING;

-- 视图改成 LEFT JOIN：多卷没有 volume 行时也能出 work 标题
CREATE OR REPLACE VIEW comic_meta.v_book_meta AS
SELECT a.site, a.rel_path, COALESCE(a.volume_id, a.work_id) AS volume_id,
       v.seq, v.title AS volume_title, v.page_count,
       w.work_id, w.title AS work_title, w.summary, w.cover, w.author
  FROM comic_meta.archive_file a
  LEFT JOIN comic_meta.volume v
         ON v.site = a.site AND v.volume_id = COALESCE(a.volume_id, a.work_id)
  LEFT JOIN comic_meta.work w
         ON w.site = a.site AND w.work_id = a.work_id;

SELECT 'archive_file' AS t, count(*) FROM comic_meta.archive_file
UNION ALL SELECT 'work', count(*) FROM comic_meta.work;
