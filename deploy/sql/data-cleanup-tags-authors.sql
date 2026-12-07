begin;
delete from book_metadata_author where name ~ '^[0-9]+$';
delete from book_metadata_author where name in ('未知','不明','匿名','无','null','None');
delete from series_metadata_tag where tag ~ '^[0-9]+$';
delete from series_metadata_tag where length(tag) > 40;
commit;
select '作者行: '||count(*) from book_metadata_author;
select '标签行: '||count(*) from series_metadata_tag;
