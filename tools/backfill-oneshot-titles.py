#!/usr/bin/env python3
"""补单行本的「id 当标题」：按 site 调 detail 取真名，写 work + series_metadata。"""
import base64, json, re, subprocess, sys, time, urllib.request

API = "http://127.0.0.1:25600/api/v1/download/native"
def env_of(c,k):
    out = subprocess.run(["docker","inspect",c,"--format","{{range .Config.Env}}{{println .}}{{end}}"],capture_output=True,text=True).stdout
    for l in out.splitlines():
        if l.startswith(k+"="): return l.split("=",1)[1]
    return ""
AUTH = "Basic " + base64.b64encode(f'{env_of("mangrab","MANGRAB_KOMGA_USER")}:{env_of("mangrab","MANGRAB_KOMGA_PASS")}'.encode()).decode()
def psql(sql):
    r = subprocess.run(["docker","exec","komga","gosu","postgres","psql","-d","komga_pgtest","-Atc",sql],capture_output=True,text=True)
    if r.returncode: raise RuntimeError(r.stderr[:300])
    return [l for l in r.stdout.splitlines() if l]
def api(path, tries=3):
    for i in range(tries):
        try:
            req = urllib.request.Request(API+path, headers={"Authorization": AUTH})
            with urllib.request.urlopen(req, timeout=40) as r: return json.loads(r.read().decode())
        except Exception:
            if i == tries-1: raise
            time.sleep(8)
def esc(s): return s.replace("'","''")

rows = psql("select s.id||chr(9)||s.url from series s join series_metadata sm on sm.series_id=s.id "
            "where s.deleted_date is null and sm.title_lock=false and sm.title ~ '^[0-9a-f]{1,32}$' limit 300")
print("待补单行本标题:", len(rows), flush=True)
ok=0
for row in rows:
    sid,url = row.split("\t")
    m = re.search(r"/content/(wnacg|jm|pica)/oneshots/[^/]+/([^/]+)\.cbz", url)
    if not m:
        print("  跳过(非单行本)", url[:50], flush=True); continue
    site,cid = m.group(1), m.group(2)
    try: d = api(f"/detail/{site}/{cid}")
    except Exception as e:
        print(f"  {site}/{cid}: 失败 {e}", flush=True); continue
    title = (d.get("title") or "").strip()
    if not title: continue
    psql(f"insert into comic_meta.work (site,work_id,title,updated_at) values ('{site}','{esc(cid)}','{esc(title)}',now()) "
         "on conflict (site,work_id) do update set title=coalesce(nullif(excluded.title,''), comic_meta.work.title), updated_at=now()")
    psql(f"update series_metadata set title='{esc(title)}', title_sort='{esc(title)}', last_modified_date=now() where series_id='{sid}' and title_lock=false")
    # 2026-12-15: 书层（book_metadata）也要同步，否则单行本 book 层标题仍是占位 name
    psql(f"update book_metadata bm set title='{esc(title)}' from book b where b.id=bm.book_id and b.series_id='{sid}' and b.oneshot and bm.title=b.name")
    ok+=1
    print(f"  {site}/{cid}: {title[:36]}", flush=True)
print(f"完成 {ok}/{len(rows)}", flush=True)
