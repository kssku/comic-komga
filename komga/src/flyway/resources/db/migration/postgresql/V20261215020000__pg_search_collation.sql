-- 2026-12-15 PG 与项目查询语义对齐
-- 1) 搜索路径（SearchOperatorUtils.udfStripAccents）在 PG 调 unaccent()，
--    缺扩展时所有 title/author/tag 条件搜索 500（实测：books/list title contains）。
CREATE EXTENSION IF NOT EXISTS unaccent;

-- 2) SQLite 的 NOCASE 在 PG 没有等价物（Utils.noCase 之前降级成 no-op，排序/等值比较变大小写敏感）。
--    ICU nondeterministic collation：strength=2（大小写不敏感，重音敏感），对应 NOCASE 语义。
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_collation WHERE collname = 'ci') THEN
    CREATE COLLATION ci (provider = icu, locale = 'und-u-ks-level2', deterministic = false);
  END IF;
END $$;
