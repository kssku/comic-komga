
begin;
create temp table amap(tag text, genre text);
insert into amap values ('女仆','女仆'),('女僕','女仆'),('巫女','巫女'),('修女','修女'),('护士','护士'),('教师','教师'),('老师','教师'),('OL','OL'),('兔女郎','兔女郎'),('小恶魔','小恶魔'),('雌小鬼','雌小鬼'),('病娇','病娇'),('奴隶','奴隶'),('公主','公主'),('女王','女王'),('忍者','忍者'),('魔法师','魔法师'),('精灵','精灵'),('吸血鬼','吸血鬼'),('天使','天使'),('恶魔','恶魔'),('人外','人外'),('兽耳','兽耳'),('猫耳','猫耳'),('猫女','猫女'),('史莱姆','史莱姆'),('哥布林','哥布林'),('扶她','扶她'),('扶他','扶她'),('伪娘','伪娘'),('男娘','伪娘'),('性转换','性转换'),('黑皮','黑皮'),('双马尾','双马尾'),('呆毛','呆毛'),('眼镜娘','眼镜娘');
insert into series_metadata_genre (series_id, genre)
select distinct t.series_id, a.genre
  from series_metadata_tag t join amap a on a.tag = t.tag
on conflict do nothing;
commit;
select 'genres 行: '||count(*)||' 覆盖系列: '||count(distinct series_id)||' 题材数: '||count(distinct genre) from series_metadata_genre;
select g||' x'||c from (select genre g, count(*) c from series_metadata_genre group by 1) t order by c desc limit 8;
