-- 1) 找出重复 (library_id, url)，保留书最多的那条
WITH dups AS (
  SELECT library_id, url, (array_agg(id ORDER BY book_count DESC, created_date))[1] AS keeper
    FROM series
   WHERE deleted_date IS NULL
   GROUP BY library_id, url
  HAVING count(*) > 1
)
UPDATE series s
   SET deleted_date = now()
  FROM dups d
 WHERE s.library_id = d.library_id
   AND s.url = d.url
   AND s.id <> d.keeper
   AND s.deleted_date IS NULL;

-- 2) 被软删系列里的书一起软删（这些路径在保留系列里已有）
UPDATE book b
   SET deleted_date = now()
  FROM series s
 WHERE b.series_id = s.id
   AND s.deleted_date IS NOT NULL
   AND b.deleted_date IS NULL;

-- 3) 加唯一索引防复发（Komga 查询都带 deleted_date IS NULL）
CREATE UNIQUE INDEX IF NOT EXISTS idx__series__library_url_unique
  ON series (library_id, url) WHERE deleted_date IS NULL;

SELECT 'series_active' AS t, count(*) FROM series WHERE deleted_date IS NULL
UNION ALL SELECT 'series_dups', count(*) FROM (
  SELECT library_id, url FROM series WHERE deleted_date IS NULL GROUP BY 1,2 HAVING count(*)>1
) x;
