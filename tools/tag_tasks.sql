drop table if exists tag_tasks;
create table tag_tasks as
select row_number() over () as id, s.id as sid, s.url
  from series s
 where s.deleted_date is null
   and not exists (select 1 from series_metadata_tag t where t.series_id = s.id);
alter table tag_tasks add primary key (id);
alter table tag_tasks add column state text default 'new';
alter table tag_tasks add column err text;
create index tag_tasks_state_idx on tag_tasks (state, id);
select state, count(*) from tag_tasks group by 1;
