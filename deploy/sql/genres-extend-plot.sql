
begin;
create temp table gmap(tag text, genre text);
insert into gmap values ('纯爱','纯爱'),('BL','BL'),('百合','百合'),('强暴','强暴'),('强奸','强暴'),('强暴集团','强暴'),('剧情','剧情'),('剧情向','剧情'),('NTR','NTR'),('牛头人','NTR'),('怀孕','怀孕'),('校园','校园'),('后宫','后宫'),('后宫闪光','后宫'),('CI后宫','后宫'),('便器后宫','后宫'),('耽美花园','耽美'),('堕落','恶堕'),('恶堕','恶堕'),('搞笑','搞笑'),('出轨','出轨'),('出轨癖','出轨'),('凌辱','凌辱'),('百合花园','百合'),('日常','日常'),('恋爱喜剧','恋爱喜剧'),('出产','出产'),('分娩','出产'),('复仇','复仇'),('复仇向','复仇'),('背德','背德'),('奇幻/魔幻','奇幻');
insert into series_metadata_genre (series_id, genre)
select distinct t.series_id, g.genre
  from series_metadata_tag t join gmap g on g.tag = t.tag
on conflict do nothing;
commit;
select 'genres 行: '||count(*)||' 覆盖系列: '||count(distinct series_id) from series_metadata_genre;
