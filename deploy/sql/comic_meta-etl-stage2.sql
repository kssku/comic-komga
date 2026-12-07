-- 阶段 2：把 komga_meta（旧前缀表）回填进 comic_meta 统一模型
-- 运行库：komga_pgtest；源库：komga_meta（同实例，走 postgres_fdw + trust 认证）

CREATE EXTENSION IF NOT EXISTS postgres_fdw;

DROP SERVER IF EXISTS meta_legacy CASCADE;
CREATE SERVER meta_legacy
  FOREIGN DATA WRAPPER postgres_fdw
  OPTIONS (host '127.0.0.1', port '5432', dbname 'komga_meta');

CREATE USER MAPPING FOR CURRENT_USER SERVER meta_legacy
  OPTIONS (user 'comic', password '');

DROP SCHEMA IF EXISTS legacy CASCADE;
CREATE SCHEMA legacy;
IMPORT FOREIGN SCHEMA public
  LIMIT TO (archive_file,
            wnacg_volumes, wnacg_works, wnacg_archive,
            jm_volumes, jm_works, jm_archive,
            pica_volumes, pica_works, pica_archive)
  FROM SERVER meta_legacy INTO legacy;

TRUNCATE comic_meta.work, comic_meta.volume, comic_meta.archive_file, comic_meta.archive_state CASCADE;

-- ── work：每个 (site, 归档里的作品 id) 一行，标题取自该 id 的卷行 ──────────
INSERT INTO comic_meta.work (site, work_id, title, summary, cover, source_url, volume_count)
SELECT 'wnacg', a.work_id, v.title, v.description, v.cover, v.source_url, w.volume_count
  FROM (SELECT DISTINCT comic_id AS work_id FROM legacy.archive_file WHERE site = 'wnacg') a
  LEFT JOIN legacy.wnacg_volumes v ON v.comic_id = a.work_id
  LEFT JOIN legacy.wnacg_works w ON w.work_id = v.work_id;

INSERT INTO comic_meta.work (site, work_id, title, summary, cover, source_url, volume_count, pub_date, author)
SELECT 'jm', a.work_id, v.title, v.description, v.cover, v.source_url, w.volume_count, w.pub_date, w.author
  FROM (SELECT DISTINCT comic_id AS work_id FROM legacy.archive_file WHERE site = 'jm') a
  LEFT JOIN legacy.jm_volumes v ON v.comic_id = a.work_id
  LEFT JOIN legacy.jm_works w ON w.work_id = v.work_id;

INSERT INTO comic_meta.work (site, work_id, title, summary, cover, source_url, volume_count)
SELECT 'pica', a.work_id, v.title, v.description, v.cover, v.source_url, w.volume_count
  FROM (SELECT DISTINCT comic_id AS work_id FROM legacy.archive_file WHERE site = 'pica') a
  LEFT JOIN legacy.pica_volumes v ON v.comic_id = a.work_id
  LEFT JOIN legacy.pica_works w ON w.work_id = v.work_id;

-- ── volume：v1 一个作品一卷（多卷的章节级键源库没有，留待回填）──────────
INSERT INTO comic_meta.volume (site, volume_id, work_id, seq, title, page_count, layout)
SELECT a.site, a.work_id, a.work_id, 1, v.title, v.page_count,
       CASE WHEN a.has_series THEN 'series' ELSE 'oneshots' END
  FROM (
    SELECT site, comic_id AS work_id, bool_or(layout = 'series') AS has_series
      FROM legacy.archive_file GROUP BY site, comic_id
  ) a
  LEFT JOIN LATERAL (
    SELECT v.title, v.page_count
      FROM legacy.wnacg_volumes v
     WHERE a.site = 'wnacg' AND v.comic_id = a.work_id
    UNION ALL
    SELECT v.title, v.page_count
      FROM legacy.jm_volumes v
     WHERE a.site = 'jm' AND v.comic_id = a.work_id
    UNION ALL
    SELECT v.title, v.page_count
      FROM legacy.pica_volumes v
     WHERE a.site = 'pica' AND v.comic_id = a.work_id
    LIMIT 1
  ) v ON true;

-- ── archive_file：路径 ↔ 键（多卷只有 work 级键）────────────────────────
INSERT INTO comic_meta.archive_file (site, work_id, volume_id, seq, layout, bucket, rel_path, bytes)
SELECT site, comic_id,
       CASE WHEN layout = 'oneshots' THEN comic_id ELSE NULL END,
       seq, layout, bucket, rel_path, bytes
  FROM legacy.archive_file;

-- ── archive_state：只有单卷能一一对应 ─────────────────────────────────
INSERT INTO comic_meta.archive_state (site, volume_id, state, downloaded, retry_count)
SELECT 'wnacg', s.comic_id, s.state, COALESCE(s.downloaded,0), COALESCE(s.retry_count,0)
  FROM legacy.wnacg_archive s
  JOIN comic_meta.volume v ON v.site = 'wnacg' AND v.volume_id = s.comic_id
ON CONFLICT (site, volume_id) DO NOTHING;

INSERT INTO comic_meta.archive_state (site, volume_id, state, downloaded, retry_count)
SELECT 'jm', s.comic_id, s.state, COALESCE(s.downloaded,0), COALESCE(s.retry_count,0)
  FROM legacy.jm_archive s
  JOIN comic_meta.volume v ON v.site = 'jm' AND v.volume_id = s.comic_id
ON CONFLICT (site, volume_id) DO NOTHING;

INSERT INTO comic_meta.archive_state (site, volume_id, state, downloaded, retry_count)
SELECT 'pica', s.comic_id, s.state, COALESCE(s.downloaded,0), COALESCE(s.retry_count,0)
  FROM legacy.pica_archive s
  JOIN comic_meta.volume v ON v.site = 'pica' AND v.volume_id = s.comic_id
ON CONFLICT (site, volume_id) DO NOTHING;

ANALYZE comic_meta.work;
ANALYZE comic_meta.volume;
ANALYZE comic_meta.archive_file;
ANALYZE comic_meta.archive_state;

SELECT 'work' AS t, count(*) FROM comic_meta.work
UNION ALL SELECT 'volume', count(*) FROM comic_meta.volume
UNION ALL SELECT 'archive_file', count(*) FROM comic_meta.archive_file
UNION ALL SELECT 'archive_state', count(*) FROM comic_meta.archive_state;
