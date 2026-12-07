-- 默认：wnacg / jm 是日文原版，pica 是中文平台
update series_metadata sm set language='ja'
  from series s where s.id = sm.series_id and (s.url like '%/wnacg/%' or s.url like '%/jm/%');
update series_metadata sm set language='zh'
  from series s where s.id = sm.series_id and s.url like '%/pica/%';

-- 有中文/汉化标记（标签或标题）→ zh
update series_metadata sm set language='zh'
  from series s
 where s.id = sm.series_id
   and (s.url like '%/wnacg/%' or s.url like '%/jm/%')
   and (
     exists (select 1 from series_metadata_tag t where t.series_id = s.id
              and t.tag in ('中文','漢化','汉化','中国翻訳','中文翻译','中国翻译'))
     or sm.title ilike '%中国翻訳%' or sm.title ilike '%中国翻译%'
     or sm.title ilike '%汉化%' or sm.title ilike '%漢化%' or sm.title ilike '%中文%'
   );

-- pica 生肉 → ja
update series_metadata sm set language='ja'
  from series s
 where s.id = sm.series_id and s.url like '%/pica/%'
   and exists (select 1 from series_metadata_tag t where t.series_id = s.id and t.tag = '生肉');

select 'zh: '||count(*) filter (where language='zh')||'  ja: '||count(*) filter (where language='ja')||'  其他: '||count(*) filter (where language is null or language not in ('zh','ja')) from series_metadata;

-- 说明：Komga 的 language 是自由文本，UI 的「语言」筛选读的就是这个值。
--   zh = 中文（含汉化）；ja = 日文原版/生肉。
-- 规则：按源给默认（wnacg/jm=ja，pica=zh），再用标签与标题里的中文/汉化标记覆盖成 zh，
--       pica 的「生肉」标签覆盖成 ja。
