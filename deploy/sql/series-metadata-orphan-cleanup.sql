begin;
create temp table orphan_series on commit drop as
  select sm.series_id from series_metadata sm
   where not exists (select 1 from series s where s.id = sm.series_id);

delete from series_metadata_genre where series_id in (select series_id from orphan_series);
delete from series_metadata_tag   where series_id in (select series_id from orphan_series);
delete from series_metadata_genre where series_id not in (select id from series);
delete from series_metadata_tag   where series_id not in (select id from series);
delete from series_metadata where series_id in (select series_id from orphan_series);
commit;

select 'series_metadata: '||count(*) from series_metadata;
select 'series: '||count(*) from series;
select '— 清理后孤儿: '||count(*) from series_metadata sm where not exists(select 1 from series s where s.id=sm.series_id);
