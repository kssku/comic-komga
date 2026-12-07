#!/usr/bin/env python3
"""用原生 jm 源回填数字标题（work + series_metadata）。

用法（在 mx 上）：python3 tools/backfill-jm-titles.py [数量]
"""
import base64
import json
import re
import subprocess
import sys
import time
import urllib.request

LIMIT = int(sys.argv[1]) if len(sys.argv) > 1 else 200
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


def psql(sql):
    r = subprocess.run(
        ["docker", "exec", "komga", "gosu", "postgres", "psql", "-d", "komga_pgtest", "-Atc", sql],
        capture_output=True, text=True,
    )
    if r.returncode:
        raise RuntimeError(r.stderr[:300])
    return [l for l in r.stdout.splitlines() if l]


def api(path):
    req = urllib.request.Request(API + path, headers={"Authorization": AUTH})
    with urllib.request.urlopen(req, timeout=40) as r:
        return json.loads(r.read().decode())


def esc(s):
    return s.replace("'", "''")


rows = psql(
    "select s.id||chr(9)||s.url from series s "
    "join series_metadata sm on sm.series_id=s.id "
    "where s.deleted_date is null and s.url like '%/jm/series/%' "
    "and sm.title_lock=false and sm.title ~ '^[0-9a-fA-F]{1,32}$' "
    "limit " + str(LIMIT)
)
print("待补 jm 系列:", len(rows), flush=True)
ok = 0
for row in rows:
    kid, url = row.split("\t")
    m = re.search(r"/jm/series/[^/]+/(\d+)/?$", url)
    if not m:
        continue
    aid = m.group(1)
    try:
        d = api(f"/detail/jm/{aid}")
    except Exception as e:
        print(f"  {aid}: 详情失败 {e}", flush=True)
        continue
    title = (d.get("title") or "").strip()
    if not title:
        print(f"  {aid}: 无标题", flush=True)
        continue
    summary = (d.get("description") or "").strip()
    psql(
        "insert into comic_meta.work (site, work_id, title, summary, updated_at) "
        f"values ('jm','{aid}','{esc(title)}','{esc(summary)}',now()) "
        "on conflict (site, work_id) do update set "
        "title=coalesce(nullif(excluded.title,''), comic_meta.work.title), "
        "summary=coalesce(nullif(excluded.summary,''), comic_meta.work.summary), updated_at=now()"
    )
    psql(
        "update series_metadata set title='" + esc(title) + "', title_sort='" + esc(title) + "', "
        "last_modified_date=now() where series_id='" + kid + "' and title_lock=false"
    )
    ok += 1
    print(f"  {aid}: {title[:40]}", flush=True)
    time.sleep(0.4)
print(f"完成 {ok}/{len(rows)}", flush=True)
