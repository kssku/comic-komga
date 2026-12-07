-- 保留每组 ctid 最小的一条，其余按 ctid 精确删除
create temp table dup_tids as
select ctid from (
  select ctid, row_number() over (partition by book_id, name, role order by ctid) rn
    from book_metadata_author
) t where rn > 1;

delete from book_metadata_author where ctid in (select ctid from dup_tids);
select '删除: '||count(*) from dup_tids;
select '重复剩余: '||count(*) from (select book_id,name,role from book_metadata_author group by 1,2,3 having count(*)>1) x;
