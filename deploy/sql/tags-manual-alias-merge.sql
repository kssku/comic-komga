
begin;
create temp table tmap(old_tag text, new_tag text);
insert into tmap values ('牛头人','NTR'),('百合花园','百合'),('耽美花园','耽美'),('后宫闪光','后宫'),('CI后宫','后宫'),('便器后宫','后宫'),('强暴集团','强暴'),('出轨癖','出轨'),('剧情向','剧情'),('复仇向','复仇');
create temp table tplan as
select t.ctid tid, t.series_id sid, t.tag old_tag, m.new_tag
  from series_metadata_tag t join tmap m on t.tag = m.old_tag;
insert into backup_tag_merges_20261208 (series_id, old_tag, new_tag)
select sid, old_tag, new_tag from tplan;
create temp table tkeep as
select p.sid, lower(p.new_tag) k, min(p.tid) keep_tid from tplan p
 where not exists (select 1 from series_metadata_tag x where x.series_id=p.sid and lower(x.tag)=lower(p.new_tag))
 group by 1,2;
delete from series_metadata_tag t using tplan p
 where t.ctid = p.tid
   and (exists (select 1 from series_metadata_tag x where x.series_id=p.sid and lower(x.tag)=lower(p.new_tag))
        or p.tid <> (select k.keep_tid from tkeep k where k.sid=p.sid and k.k=lower(p.new_tag)));
update series_metadata_tag t set tag = p.new_tag from tplan p where t.ctid = p.tid;
commit;
select '标签行: '||count(*)||' 词: '||(select count(distinct tag) from series_metadata_tag) from series_metadata_tag;
