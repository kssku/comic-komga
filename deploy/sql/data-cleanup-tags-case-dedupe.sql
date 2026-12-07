
begin;
delete from series_metadata_tag a
 using series_metadata_tag b
 where a.series_id = b.series_id and lower(a.tag) = lower(b.tag) and a.ctid > b.ctid;
commit;
select '标签行: '||count(*)||' 重复组: '||(select count(*) from (select series_id, lower(tag) t from series_metadata_tag group by 1,2 having count(*)>1) x) from series_metadata_tag;
