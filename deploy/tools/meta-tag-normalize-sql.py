import json

idmap, creates = json.load(open('/tmp/meta_tagmap.json'))

def esc(s): return s.replace("'", "''")
# 需要的目标名在建表前先插入
vals_new = ",".join(f"('{esc(site)}','{esc(name)}')" for site, name in creates)
vals_map = ",".join(f"({tid},'{esc(site)}','{esc(name)}')" for tid, site, name in idmap)

sql = f"""
begin;
create table if not exists comic_meta.backup_tag_merges_20261208 (
  tag_id bigint, site text, old_name text, new_name text,
  moved_at timestamptz default now());

create temp table new_tags(site text, name text);
insert into new_tags values {vals_new};
insert into comic_meta.tag (site, name)
select site, name from new_tags
on conflict do nothing;

create temp table idmap(old_id bigint, site text, new_name text);
insert into idmap values {vals_map};

insert into comic_meta.backup_tag_merges_20261208 (tag_id, site, old_name, new_name)
select m.old_id, m.site, t.name, m.new_name
  from idmap m join comic_meta.tag t on t.id = m.old_id;

create temp table idmap2 as
select m.old_id, n.id as new_id, m.site
  from idmap m join comic_meta.tag n on n.site = m.site and n.name = m.new_name;

insert into comic_meta.work_tag (site, work_id, tag_id)
select wt.site, wt.work_id, m.new_id
  from comic_meta.work_tag wt join idmap2 m on m.old_id = wt.tag_id
on conflict do nothing;

delete from comic_meta.work_tag wt using idmap2 m where wt.tag_id = m.old_id;
delete from comic_meta.tag t using idmap2 m where t.id = m.old_id;
commit;

select 'tag 行: '||count(*)||' / 去重名: '||count(distinct lower(name)) from comic_meta.tag;
select 'work_tag: '||count(*) from comic_meta.work_tag;
"""
open('/tmp/meta_tags_cleanup.sql','w').write(sql)
print("SQL 大小 MB:", round(len(sql.encode())/1048576, 1))
