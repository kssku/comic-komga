-- 题材映射：tag（站点原词） -> genre（归并后的题材）
drop table if exists tmp_genre_map;
create temp table tmp_genre_map(tag text, genre text);
insert into tmp_genre_map(tag, genre) values
 ('人妻','人妻'), ('姐姐系','姐姐'), ('妹妹','妹妹'), ('萝莉','萝莉'), ('正太','正太'),
 ('学生','校园'), ('校服','校园'), ('校园','校园'), ('教师','教师'), ('老师','教师'),
 ('护士','护士'), ('女仆','女仆'), ('制服','制服'),
 ('百合','百合'), ('百合花園','百合'), ('BL','BL'), ('耽美','耽美'), ('耽美花園','耽美'),
 ('纯爱','纯爱'), ('劇情','剧情'), ('剧情','剧情'), ('喜剧','喜剧'), ('恐怖','恐怖'),
 ('奇幻','奇幻'), ('科幻','科幻'), ('悬疑','悬疑'), ('动作','动作'),
 ('后宫','后宫'), ('後宮閃光','后宫'), ('NTR','NTR'), ('强暴','强暴'), ('強暴','强暴'),
 ('调教','调教'), ('SM','SM'), ('触手','触手'), ('兽耳娘','兽耳'), ('兽耳','兽耳'),
 ('扶她','扶他'), ('扶他樂園','扶他'), ('伪娘','伪娘'), ('偽娘哲學','伪娘'),
 ('性转换','性转换'), ('性轉換','性转换'),
 ('野外 / 露出','露出'), ('露出','露出'), ('怀孕','怀孕'), ('人外','人外'), ('非人类','人外'),
 ('同人','同人'), ('短篇','短篇'), ('全彩','全彩');

insert into series_metadata_genre (series_id, genre)
select distinct s.id, m.genre
  from series s
  join series_metadata_tag t on t.series_id = s.id
  join tmp_genre_map m on m.tag = t.tag
 where s.url like '%/pica/%'
on conflict do nothing;

select 'genres 行: '||count(*) from series_metadata_genre;
select '覆盖系列: '||count(distinct series_id) from series_metadata_genre;
select genre||' '||count(*) from series_metadata_genre group by 1 order by 2 desc limit 15;
