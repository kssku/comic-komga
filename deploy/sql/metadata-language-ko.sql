-- pica 里的韩漫：标题含韩文音节 → ko，并补一个「韩漫」标签便于筛选
update series_metadata sm set language='ko'
  from series s
 where s.id = sm.series_id
   and s.url like '%/pica/%'
   and sm.title ~ '[가-힣]';

insert into series_metadata_tag (series_id, tag)
select s.id, '韩漫'
  from series s join series_metadata sm on sm.series_id = s.id
 where s.url like '%/pica/%' and sm.title ~ '[가-힣]'
on conflict do nothing;

select language||': '||c from (select language, count(*) c from series_metadata group by 1) t order by c desc;
