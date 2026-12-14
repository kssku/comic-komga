-- WARNING: 本文件会 DROP + CREATE 任务表；重建前先停对应池子（cover-pool / 标签 worker），否则 claimed 行丢失
drop table if exists cover_tasks;
create table cover_tasks as
select row_number() over () as id,
       a.site,
       a.rel_path,
       case when a.site='pica' then nullif(a.work_id,'') else coalesce(nullif(a.volume_id,''), nullif(a.work_id,'')) end as cid,
       coalesce(w.cover,'') as stored_cover
  from comic_meta.archive_file a
  left join comic_meta.work w on w.site = a.site and w.work_id = a.work_id
  left join cover_keys c on c.k = left(encode(digest(a.rel_path,'sha256'),'hex'),16)
 where c.k is null
   and a.site in ('wnacg','jm','pica')
   and coalesce(nullif(a.volume_id,''), nullif(a.work_id,'')) is not null;
alter table cover_tasks add primary key (id);
alter table cover_tasks add column state text default 'new';
alter table cover_tasks add column err text;
create index cover_tasks_state_idx on cover_tasks (state, id);
select state, count(*) from cover_tasks group by 1;
