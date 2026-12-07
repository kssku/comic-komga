drop table if exists tmp_genre_map_jm;
create temp table tmp_genre_map_jm(tag text, genre text);
insert into tmp_genre_map_jm(tag, genre) values
 ('御姐','御姐'), ('剧情向','剧情'), ('纯爱','纯爱'), ('萝莉','萝莉'), ('校园','校园'),
 ('校服','校园'), ('痴女','痴女'), ('束缚/调教/凌辱','调教'), ('强暴','强暴'), ('熟女','熟女'),
 ('近亲乱伦','近亲'), ('NTR','NTR'), ('正太','正太'), ('野砲露出','露出'), ('伪娘','伪娘'),
 ('全彩','全彩'), ('百合','百合'), ('后宫','后宫'), ('性转换','性转换'), ('人外','人外'),
 ('Comedy','喜剧'), ('Fantasy','奇幻'), ('Romance','恋爱'), ('Drama','剧情'), ('Action','动作'),
 ('Horror','恐怖'), ('Mystery','悬疑'), ('Sci-Fi','科幻'), ('Supernatural','超自然'),
 ('Harem','后宫'), ('School Life','校园'), ('Adult','成人'), ('Mature','成人'), ('Smut','成人'),
 ('BL','BL'), ('Yaoi','BL'), ('Yuri','百合');

insert into series_metadata_genre (series_id, genre)
select distinct s.id, m.genre
  from series s
  join series_metadata_tag t on t.series_id = s.id
  join tmp_genre_map_jm m on m.tag = t.tag
 where s.url like '%/jm/%'
on conflict do nothing;

select 'genres 总行: '||count(*) from series_metadata_genre;
select '覆盖系列: '||count(distinct series_id) from series_metadata_genre;
select g||' '||c from (select genre g, count(*) c from series_metadata_genre group by 1) t order by c desc limit 10;
