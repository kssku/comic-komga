#!/usr/bin/env python3
"""存量回填：给缺总标题的 wnacg 多卷系列补 volumes 行并触发刷新。

背景：wnacg 的 {site}_volumes 以**章节 id** 为键，而 archive_file 用**系列 id**，
所以系列页只能显示数字目录名。jm/pica 的 volumes 本来就是系列 id 键，不需要回填。

用法（在 mx 上）：python3 tools/backfill-series-titles.py [数量]
"""
import json, re, subprocess, sys, time, urllib.request, base64

LIMIT = int(sys.argv[1]) if len(sys.argv) > 1 else 20
API = "http://127.0.0.1:25600/api/v1/download/native"

def env_of(c, k):
    out = subprocess.run(["docker","inspect",c,"--format","{{range .Config.Env}}{{println .}}{{end}}"],capture_output=True,text=True).stdout
    for l in out.splitlines():
        if l.startswith(k+"="): return l.split("=",1)[1]
    return ""

AUTH = "Basic " + base64.b64encode(f'{env_of("mangrab","MANGRAB_KOMGA_USER")}:{env_of("mangrab","MANGRAB_KOMGA_PASS")}'.encode()).decode()

def psql(sql, db="komga_meta"):
    r = subprocess.run(["docker","exec","komga","gosu","postgres","psql","-d",db,"-Atc",sql],capture_output=True,text=True)
    if r.returncode: raise RuntimeError(r.stderr[:300])
    return [l for l in r.stdout.splitlines() if l]

def api(path):
    req = urllib.request.Request(API+path, headers={"Authorization": AUTH})
    with urllib.request.urlopen(req, timeout=30) as r: return json.loads(r.read().decode())

def post(url):
    req = urllib.request.Request(url, method="POST", headers={"Authorization": AUTH})
    with urllib.request.urlopen(req, timeout=30) as r: return r.status

def find_title(o):
    if isinstance(o, dict):
        for k in ("title","name"):
            v = o.get(k)
            if isinstance(v,str) and v.strip(): return v.strip()
        for v in o.values():
            t = find_title(v)
            if t: return t
    elif isinstance(o, list):
        for v in o[:5]:
            t = find_title(v)
            if t: return t
    return None

rows = psql("select id||chr(9)||url from series where oneshot=false and url like '%/wnacg/series/%' limit " + str(LIMIT), db="komga_pgtest")
print("待补系列:", len(rows), flush=True)
ok = 0
for row in rows:
    kid, url = row.split("\t")
    m = re.search(r"/wnacg/series/[^/]+/(\d+)/?$", url)
    if not m: continue
    sid = m.group(1)
    try:
        title = find_title(api(f"/detail/wnacg/{sid}"))
    except Exception as e:
        print(f"  {sid}: 详情失败 {e}", flush=True); continue
    if not title:
        print(f"  {sid}: 无标题", flush=True); continue
    t = title.replace("'", "''")
    psql("insert into wnacg_volumes (comic_id,title,updated_at_unix) values "
         f"('{sid}','{t}',extract(epoch from now())::bigint) on conflict (comic_id) do update set "
         "title=excluded.title, updated_at_unix=excluded.updated_at_unix")
    try: post(f"http://127.0.0.1:25600/api/v1/series/{kid}/metadata/refresh")
    except Exception as e: print(f"  {sid}: 刷新失败 {e}", flush=True)
    ok += 1
    print(f"  {sid}: {title[:40]}", flush=True)
    time.sleep(0.5)
print(f"完成 {ok}/{len(rows)}", flush=True)
