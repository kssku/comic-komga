-- 统一元数据模型 comic_meta v2（幂等）
-- 设计说明见 docs/metadata-unified-schema.md
-- 目标库：Komga 主库（与 SERIES/BOOK 同库，单次备份覆盖）

CREATE SCHEMA IF NOT EXISTS comic_meta;

-- ── 源 ────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS comic_meta.source (
  site         text PRIMARY KEY,
  display_name text NOT NULL,
  base_url     text,
  enabled      boolean NOT NULL DEFAULT true,
  created_at   timestamptz NOT NULL DEFAULT now()
);

INSERT INTO comic_meta.source (site, display_name, base_url) VALUES
  ('wnacg', '绅士漫画', 'https://www.wnacg.com'),
  ('jm',    '禁漫',     NULL),
  ('pica',  '哔咔',     NULL)
ON CONFLICT (site) DO NOTHING;

-- ── 作品（系列级）─────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS comic_meta.work (
  site         text NOT NULL REFERENCES comic_meta.source(site),
  work_id      text NOT NULL,
  title        text,
  title_sort   text,
  summary      text,
  cover        text,
  source_url   text,
  author       text,
  status       text,
  volume_count int,
  pub_date     date,
  created_at   timestamptz NOT NULL DEFAULT now(),
  updated_at   timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (site, work_id)
);

-- ── 卷/话（书籍级）────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS comic_meta.volume (
  site         text NOT NULL,
  volume_id    text NOT NULL,
  work_id      text NOT NULL,
  seq          int  NOT NULL DEFAULT 1,
  title        text,
  page_count   int,
  source_url   text,
  layout       text NOT NULL CHECK (layout IN ('oneshots', 'series')),
  created_at   timestamptz NOT NULL DEFAULT now(),
  updated_at   timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (site, volume_id),
  FOREIGN KEY (site, work_id) REFERENCES comic_meta.work(site, work_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx__volume__work ON comic_meta.volume (site, work_id, seq);

-- ── 标签 / 分类 ──────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS comic_meta.tag (
  id   bigserial PRIMARY KEY,
  site text NOT NULL,
  name text NOT NULL,
  UNIQUE (site, name)
);

CREATE TABLE IF NOT EXISTS comic_meta.work_tag (
  site    text NOT NULL,
  work_id text NOT NULL,
  tag_id  bigint NOT NULL REFERENCES comic_meta.tag(id) ON DELETE CASCADE,
  PRIMARY KEY (site, work_id, tag_id),
  FOREIGN KEY (site, work_id) REFERENCES comic_meta.work(site, work_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS comic_meta.category (
  id   bigserial PRIMARY KEY,
  site text NOT NULL,
  name text NOT NULL,
  UNIQUE (site, name)
);

CREATE TABLE IF NOT EXISTS comic_meta.volume_category (
  site        text NOT NULL,
  volume_id   text NOT NULL,
  category_id bigint NOT NULL REFERENCES comic_meta.category(id) ON DELETE CASCADE,
  PRIMARY KEY (site, volume_id, category_id),
  FOREIGN KEY (site, volume_id) REFERENCES comic_meta.volume(site, volume_id) ON DELETE CASCADE
);

-- ── 归档：路径 ↔ 键（唯一权威）────────────────────────────────────
CREATE TABLE IF NOT EXISTS comic_meta.archive_file (
  site       text NOT NULL,
  work_id    text NOT NULL,
  -- 多卷只有作品级键（archive_file 记录的是系列 id + seq），单卷时等于 work_id
  volume_id  text,
  seq        int  NOT NULL DEFAULT 1,
  layout     text NOT NULL CHECK (layout IN ('oneshots', 'series')),
  bucket     text,
  bucket_year int,
  rel_path   text NOT NULL,
  bytes      bigint,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (site, work_id, seq)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx__archive_file__path
  ON comic_meta.archive_file (site, rel_path);

CREATE INDEX IF NOT EXISTS idx__archive_file__volume
  ON comic_meta.archive_file (site, volume_id) WHERE volume_id IS NOT NULL;

-- ── 归档状态 ─────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS comic_meta.archive_state (
  site        text NOT NULL,
  volume_id   text NOT NULL,
  state       text NOT NULL CHECK (state IN ('pending', 'done', 'permanent_failed')),
  downloaded  int  NOT NULL DEFAULT 0,
  retry_count int  NOT NULL DEFAULT 0,
  updated_at  timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (site, volume_id)
);

-- ── 便捷视图：书 → 作品 ──────────────────────────────────────────
CREATE OR REPLACE VIEW comic_meta.v_book_meta AS
SELECT a.site,
       a.rel_path,
       a.volume_id,
       v.seq,
       v.title        AS volume_title,
       v.page_count,
       w.work_id,
       w.title        AS work_title,
       w.summary,
       w.cover,
       w.author
  FROM comic_meta.archive_file a
  JOIN comic_meta.volume v ON v.site = a.site AND v.volume_id = COALESCE(a.volume_id, a.work_id)
  LEFT JOIN comic_meta.work w ON w.site = v.site AND w.work_id = v.work_id;
