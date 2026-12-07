#!/usr/bin/env python3
"""存量回填（统一模型版）：给 wnacg 多卷系列补 work/volume 行并刷新 Komga。

- work：comic_meta.work(site, work_id=系列 id) ← detail(seriesId).title
- volume：comic_meta.volume(volume_id=章节 id, seq=章节序号) ← chapters(seriesId)
- 写完触发 POST /api/v1/series/{id}/metadata/refresh

用法（在 mx 上）：python3 tools/backfill-series-titles.py [数量]
"""
import base64
import json
import re
import subprocess
import sys
import time
import urllib.request

LIMIT = int(sys.argv[1]) if len(sys.argv) > 1 else 50
API = "http://127.0.0.1:25600/api/v1/download/native"


def env_of(container, key):
    out = subprocess.run(
        ["docker", "inspect", container, "--format", "{{range .Config.Env}}{{println .}}{{end}}"],
        capture_output=True, text=True,
    ).stdout
    for line in out.splitlines():
        if line.startswith(key + "="):
            return line.split("=", 1)[1]
    return ""


AUTH = "Basic " + base64.b64encode(
    f'{env_of("mangrab", "MANGRAB_KOMGA_USER")}:{env_of("mangrab", "MANGRAB_KOMGA_PASS")}'.encode()
).decode()


def psql(sql, db="komga_pgtest"):
    r = subprocess.run(
        ["docker", "exec", "komga", "gosu", "postgres", "psql", "-d", db, "-Atc", sql],
        capture_output=True, text=True,
    )
    if r.returncode:
        raise RuntimeError(r.stderr[:300])
    return [l for l in r.stdout.splitlines() if l]


def api(path):
    req = urllib.request.Request(API + path, headers={"Authorization": AUTH})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode())


def post(url):
    req = urllib.request.Request(url, method="POST", headers={"Authorization": AUTH})
    with urllib.request.urlopen(req, timeout=30) as r:
        return r.status


def find_title(o):
    if isinstance(o, dict):
        for k in ("title", "name"):
            v = o.get(k)
            if isinstance(v, str) and v.strip():
                return v.strip()
        for v in o.values():
            t = find_title(v)
            if t:
                return t
    elif isinstance(o, list):
        for v in o[:5]:
            t = find_title(v)
            if t:
                return t
    return None


def esc(s):
    return s.replace("'", "''")


rows = psql(
    "select id||chr(9)||url from series where oneshot=false "
    "and url like '%/wnacg/series/%' limit " + str(LIMIT)
)
print("待补系列:", len(rows), flush=True)
ok = 0
for row in rows:
    kid, url = row.split("\t")
    m = re.search(r"/wnacg/series/[^/]+/(\d+)/?$", url)
    if not m:
        continue
    sid = m.group(1)
    try:
        title = find_title(api(f"/detail/wnacg/{sid}"))
    except Exception as e:
        print(f"  {sid}: 详情失败 {e}", flush=True)
        continue
    if title:
        psql(
            "insert into comic_meta.work (site, work_id, title, updated_at) "
            f"values ('wnacg','{sid}','{esc(title)}',now()) "
            "on conflict (site, work_id) do update set title=excluded.title, updated_at=now()"
        )
    try:
        chapters = api(f"/chapters/wnacg/{sid}")
    except Exception:
        chapters = []
    for idx, ch in enumerate(chapters or []):
        cid = str(ch.get("id", "")).strip()
        ctitle = (ch.get("title") or "").strip()
        if not cid:
            continue
        psql(
            "insert into comic_meta.volume (site, volume_id, work_id, seq, title, layout, updated_at) "
            f"values ('wnacg','{esc(cid)}','{sid}',{idx + 1},'{esc(ctitle)}','series',now()) "
            "on conflict (site, volume_id) do update set work_id=excluded.work_id, seq=excluded.seq, "
            "title=coalesce(nullif(excluded.title,''), comic_meta.volume.title), updated_at=now()"
        )
    try:
        post(f"http://127.0.0.1:25600/api/v1/series/{kid}/metadata/refresh")
    except Exception as e:
        print(f"  {sid}: 刷新失败 {e}", flush=True)
    ok += 1
    print(f"  {sid}: {title or '(无标题)'} / 章节 {len(chapters or [])}", flush=True)
    time.sleep(0.5)
print(f"完成 {ok}/{len(rows)}", flush=True)
