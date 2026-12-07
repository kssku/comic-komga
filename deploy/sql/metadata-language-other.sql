-- 其他语种：按标题文字系统与明确标签覆盖（拉丁标题不判英文，多为汉化作品的原文标题）
update series_metadata sm set language='th'
  from series s where s.id=sm.series_id and sm.title ~ '[ก-๙]';
update series_metadata sm set language='ru'
  from series s where s.id=sm.series_id and sm.title ~ '[А-яЁё]';
update series_metadata sm set language='ar'
  from series s where s.id=sm.series_id and sm.title ~ '[ا-ي]';

-- 标签明确的
update series_metadata sm set language='en'
  from series s join series_metadata_tag t on t.series_id=s.id
 where s.id=sm.series_id and t.tag in ('英文','英语','英語','ENG','English');
update series_metadata sm set language='ja'
  from series s join series_metadata_tag t on t.series_id=s.id
 where s.id=sm.series_id and t.tag in ('日文','日语','日語','日本語');
update series_metadata sm set language='ko'
  from series s join series_metadata_tag t on t.series_id=s.id
 where s.id=sm.series_id and t.tag in ('韩语','韓語','韓文','韩文','한국어');

select language||': '||c from (select language, count(*) c from series_metadata where language is not null group by 1) t order by c desc;
