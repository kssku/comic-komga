#!/usr/bin/env python3
"""回填系列标签：从各源 detail 取 tags，写 comic_meta.work_tag + Komga series_metadata_tag。

用法（在 mx 上）：python3 tools/backfill-tags.py [数量]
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


def api_retry(path, tries=3, wait=10):
    last = None
    for i in range(tries):
        try:
            return api(path)
        except Exception as e:
            last = e
            # Komga 重启期间会 Connection refused：等它起来再试
            time.sleep(wait)
    raise last


def api(path):
    req = urllib.request.Request(API + path, headers={"Authorization": AUTH})
    with urllib.request.urlopen(req, timeout=40) as r:
        return json.loads(r.read().decode())


def parse(url):
    """从 Komga series url 取 (site, workId)。"""
    m = re.search(r"/content/(wnacg|jm|pica)/(?:oneshots/[^/]+/([^/]+)\.cbz|series/[^/]+/([^/]+))", url)
    if not m:
        return None, None
    return m.group(1), (m.group(2) or m.group(3))


def esc(s):
    return s.replace("'", "''")


import os
SITE_FILTER = os.environ.get("BACKFILL_SITE", "")
site_cond = f"and s.url like '%/{SITE_FILTER}/%'" if SITE_FILTER else ""
rows = psql(
    "select s.id||chr(9)||s.url from series s "
    "where s.deleted_date is null "
    "and not exists (select 1 from series_metadata_tag t where t.series_id = s.id) "
    f"{site_cond} "
    f"limit {LIMIT}"
)
print(f"待补标签系列：{len(rows)}", flush=True)

ok = fail = 0
pending_sql = []
for row in rows:
    sid, url = row.split("\t")
    site, workid = parse(url)
    if not site:
        continue
    try:
        d = api_retry(f"/detail/{site}/{workid}")
    except Exception as e:
        fail += 1
        print(f"  失败 {site}/{workid}: {e}", flush=True)
        continue
    tags = [t for t in (d.get("tags") or []) if isinstance(t, str) and t.strip()]
    tags = list(dict.fromkeys(tags))[:40]
    if not tags:
        fail += 1
        continue
    values = ",".join(f"('{site}','{esc(t)}')" for t in tags)
    names = ",".join(f"'{esc(t)}'" for t in tags)
    pending_sql.append(
        f"insert into comic_meta.tag (site,name) values {values} on conflict (site,name) do nothing;"
        f"insert into comic_meta.work_tag (site,work_id,tag_id) "
        f"select '{site}','{esc(workid)}',id from comic_meta.tag where site='{site}' and name in ({names}) "
        "on conflict do nothing;"
        f"insert into series_metadata_tag (series_id,tag) "
        f"select '{sid}',name from comic_meta.tag where site='{site}' and name in ({names}) "
        "on conflict do nothing"
    )
    ok += 1
    if len(pending_sql) >= 20:
        psql(";".join(pending_sql))
        pending_sql.clear()
    time.sleep(0.3)
    continue

if pending_sql:
    psql(";".join(pending_sql))
print(f"完成：成功 {ok}，失败 {fail}", flush=True)
