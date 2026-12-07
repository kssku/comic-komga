
begin;
create temp table tag_norm as
select ctid as tid, series_id,
  btrim(regexp_replace(
    translate(regexp_replace(tag, '^[\[【(（ ]+|[\]】)） ]+$', '', 'g'), 'ＡＢＣＤＥＦＧＨＩＪＫＬＭＮＯＰＱＲＳＴＵＶＷＸＹＺａｂｃｄｅｆｇｈｉｊｋｌｍｎｏｐｑｒｓｔｕｖｗｘｙｚ０１２３４５６７８９', 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'),
    '\s+', ' ', 'g'
  )) as new_tag
from series_metadata_tag;

create temp table tag_rank as
select tid, series_id, new_tag,
       row_number() over (partition by series_id, lower(new_tag) order by tid) rn
  from tag_norm;

delete from series_metadata_tag t using tag_rank r
 where t.ctid = r.tid and (r.rn > 1 or btrim(r.new_tag) = '');

update series_metadata_tag t set tag = r.new_tag
  from tag_rank r
 where t.ctid = r.tid and r.rn = 1 and btrim(r.new_tag) <> '' and r.new_tag <> t.tag;
commit;
select '标签行: '||count(*)||' 去重标签: '||(select count(distinct lower(tag)) from series_metadata_tag) from series_metadata_tag;
select '仍含括号: '||count(*)||' 仍全角: '||(select count(*) from series_metadata_tag where tag ~ '[Ａ-Ｚａ-ｚ０-９]') from series_metadata_tag where tag ~ '[\[\]【】()（）]';
