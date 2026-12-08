begin;
create temp table gone as select id from book where coalesce(file_size,0)=0;
delete from book_metadata_author where book_id in (select id from gone);
delete from book_metadata_tag where book_id in (select id from gone);
delete from media_page where book_id in (select id from gone);
delete from media where book_id in (select id from gone);
delete from read_progress where book_id in (select id from gone);
delete from book_projection where book_id in (select id from gone);
delete from thumbnail_book where book_id in (select id from gone);
delete from book_metadata where book_id in (select id from gone);
delete from book where id in (select id from gone);
commit;

update series s set book_count = (select count(*) from book b where b.series_id=s.id)
 where s.book_count <> (select count(*) from book b where b.series_id=s.id);

select '书: '||count(*)||' 系列: '||(select count(*) from series) from book;
select '0 字节书: '||count(*) from book where coalesce(file_size,0)=0;
select '空系列: '||count(*) from series where book_count=0;
