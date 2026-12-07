-- 阶段 2 补充：页数回填 + 标签迁移（legacy 前缀表 → 统一 tag/work_tag）
-- 依赖：legacy schema（postgres_fdw → komga_meta）；缺表时自动补导入

IMPORT FOREIGN SCHEMA public
  LIMIT TO (wnacg_tags, wnacg_work_tags, jm_tags, jm_work_tags, pica_tags, pica_work_tags)
  FROM SERVER meta_legacy INTO legacy;

-- ── 页数：从 Komga 的 MEDIA 回填（零 FUSE I/O）──────────────────────
UPDATE comic_meta.volume v
   SET page_count = s.pc
  FROM (
    SELECT a.site, COALESCE(a.volume_id, a.work_id) AS vid, m.page_count AS pc
      FROM comic_meta.archive_file a
      JOIN book b ON b.url = 'file:/content/' || a.rel_path
      JOIN media m ON m.book_id = b.id
     WHERE m.page_count > 0
  ) s
 WHERE v.site = s.site AND v.volume_id = s.vid
   AND (v.page_count IS NULL OR v.page_count = 0);

-- ── 标签：先建 id 映射，再迁关系 ───────────────────────────────────
DROP TABLE IF EXISTS legacy.tag_map;
CREATE TABLE legacy.tag_map (site text, old_id bigint, new_id bigint, PRIMARY KEY (site, old_id));

INSERT INTO comic_meta.tag (site, name)
SELECT DISTINCT 'wnacg', name FROM legacy.wnacg_tags
ON CONFLICT (site, name) DO NOTHING;
INSERT INTO comic_meta.tag (site, name)
SELECT DISTINCT 'jm', name FROM legacy.jm_tags
ON CONFLICT (site, name) DO NOTHING;
INSERT INTO comic_meta.tag (site, name)
SELECT DISTINCT 'pica', name FROM legacy.pica_tags
ON CONFLICT (site, name) DO NOTHING;

INSERT INTO legacy.tag_map (site, old_id, new_id)
SELECT 'wnacg', t.id, c.id FROM legacy.wnacg_tags t JOIN comic_meta.tag c ON c.site = 'wnacg' AND c.name = t.name
ON CONFLICT DO NOTHING;
INSERT INTO legacy.tag_map (site, old_id, new_id)
SELECT 'jm', t.id, c.id FROM legacy.jm_tags t JOIN comic_meta.tag c ON c.site = 'jm' AND c.name = t.name
ON CONFLICT DO NOTHING;
INSERT INTO legacy.tag_map (site, old_id, new_id)
SELECT 'pica', t.id, c.id FROM legacy.pica_tags t JOIN comic_meta.tag c ON c.site = 'pica' AND c.name = t.name
ON CONFLICT DO NOTHING;

INSERT INTO comic_meta.work_tag (site, work_id, tag_id)
SELECT 'wnacg', v.comic_id, m.new_id
  FROM legacy.wnacg_work_tags wt
  JOIN legacy.wnacg_volumes v ON v.work_id = wt.work_id
  JOIN legacy.tag_map m ON m.site = 'wnacg' AND m.old_id = wt.tag_id
  JOIN comic_meta.work w ON w.site = 'wnacg' AND w.work_id = v.comic_id
ON CONFLICT DO NOTHING;

INSERT INTO comic_meta.work_tag (site, work_id, tag_id)
SELECT 'jm', v.comic_id, m.new_id
  FROM legacy.jm_work_tags wt
  JOIN legacy.jm_volumes v ON v.work_id = wt.work_id
  JOIN legacy.tag_map m ON m.site = 'jm' AND m.old_id = wt.tag_id
  JOIN comic_meta.work w ON w.site = 'jm' AND w.work_id = v.comic_id
ON CONFLICT DO NOTHING;

INSERT INTO comic_meta.work_tag (site, work_id, tag_id)
SELECT 'pica', v.comic_id, m.new_id
  FROM legacy.pica_work_tags wt
  JOIN legacy.pica_volumes v ON v.work_id = wt.work_id
  JOIN legacy.tag_map m ON m.site = 'pica' AND m.old_id = wt.tag_id
  JOIN comic_meta.work w ON w.site = 'pica' AND w.work_id = v.comic_id
ON CONFLICT DO NOTHING;

ANALYZE comic_meta.volume;
ANALYZE comic_meta.tag;
ANALYZE comic_meta.work_tag;

SELECT 'volume_with_pages' AS t, count(*) FROM comic_meta.volume WHERE page_count > 0
UNION ALL SELECT 'tag', count(*) FROM comic_meta.tag
UNION ALL SELECT 'work_tag', count(*) FROM comic_meta.work_tag;
