#!/usr/bin/env python3
"""用原生 pica 源回填数字标题。"""
import base64, json, re, subprocess, sys, time, urllib.request

API = "http://127.0.0.1:25600/api/v1/download/native"

def env_of(c, k):
    out = subprocess.run(["docker","inspect",c,"--format","{{range .Config.Env}}{{println .}}{{end}}"],capture_output=True,text=True).stdout
    for l in out.splitlines():
        if l.startswith(k+"="): return l.split("=",1)[1]
    return ""

AUTH = "Basic " + base64.b64encode(f'{env_of("mangrab","MANGRAB_KOMGA_USER")}:{env_of("mangrab","MANGRAB_KOMGA_PASS")}'.encode()).decode()

def psql(sql):
    r = subprocess.run(["docker","exec","komga","gosu","postgres","psql","-d","komga_pgtest","-Atc",sql],capture_output=True,text=True)
    if r.returncode: raise RuntimeError(r.stderr[:300])
    return [l for l in r.stdout.splitlines() if l]

def api(p):
    req = urllib.request.Request(API+p, headers={"Authorization": AUTH})
    with urllib.request.urlopen(req, timeout=40) as r: return json.loads(r.read().decode())

def esc(s): return s.replace("'", "''")

rows = psql("select s.id||chr(9)||s.url from series s join series_metadata sm on sm.series_id=s.id "
            "where s.deleted_date is null and s.url like '%/pica/%' and sm.title_lock=false "
            "and sm.title ~ '^[0-9a-fA-F]{1,32}$' limit 100")
print("待补 pica 系列:", len(rows), flush=True)
ok = 0
for row in rows:
    kid, url = row.split("\t")
    m = re.search(r"/pica/(?:oneshots/[^/]+|series/[^/]+)/([0-9a-f]{24})", url)
    if not m:
        print("  跳过（解析失败）", url[:60], flush=True); continue
    cid = m.group(1)
    try:
        d = api(f"/detail/pica/{cid}")
    except Exception as e:
        print(f"  {cid}: 失败 {e}", flush=True); continue
    title = (d.get("title") or "").strip()
    if not title: continue
    summary = (d.get("description") or "").strip()
    psql(f"insert into comic_meta.work (site,work_id,title,summary,updated_at) values ('pica','{cid}','{esc(title)}','{esc(summary)}',now()) "
         "on conflict (site,work_id) do update set title=coalesce(nullif(excluded.title,''), comic_meta.work.title), "
         "summary=coalesce(nullif(excluded.summary,''), comic_meta.work.summary), updated_at=now()")
    psql(f"update series_metadata set title='{esc(title)}', title_sort='{esc(title)}', last_modified_date=now() "
         f"where series_id='{kid}' and title_lock=false")
    ok += 1
    print(f"  {cid}: {title[:40]}", flush=True)
    time.sleep(0.4)
print(f"完成 {ok}/{len(rows)}", flush=True)
