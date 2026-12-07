#!/usr/bin/env python3
"""标签回填（任务表版）：从 tag_tasks 抢占，避免重复全表扫描。

用法：python3 backfill-tags2.py [每批数量]
"""
import base64
import json
import re
import subprocess
import sys
import time
import urllib.request

BATCH = int(sys.argv[1]) if len(sys.argv) > 1 else 20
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
    import re as _re
    # psql 会把 "UPDATE 20" 这类命令行标签也打进 stdout，必须过滤
    return [l for l in r.stdout.splitlines() if l and not _re.match(r"^(UPDATE|INSERT|DELETE|SELECT|COPY) \d+$", l)]


def api(path, tries=2):
    for i in range(tries):
        try:
            req = urllib.request.Request(API + path, headers={"Authorization": AUTH})
            with urllib.request.urlopen(req, timeout=30) as r:
                return json.loads(r.read().decode())
        except Exception as e:
            if i == tries - 1:
                raise
            time.sleep(5)


def parse(url):
    m = re.search(r"/content/(wnacg|jm|pica)/(?:oneshots/[^/]+/([^/]+)\.cbz|series/[^/]+/([^/]+))", url)
    if not m:
        return None, None
    return m.group(1), (m.group(2) or m.group(3))


def esc(s):
    return s.replace("'", "''")


claimed = psql(
    "update tag_tasks set state='claimed' "
    "where id in (select id from tag_tasks where state='new' order by id limit %d for update skip locked) "
    "returning id, sid, url" % BATCH
)
if not claimed:
    print("没有待办任务", flush=True)
    sys.exit(0)

ok = fail = 0
pending_sql = []
done_ids = []
for row in claimed:
    parts = row.split("|", 2)
    if len(parts) < 3:
        continue
    tid, sid, url = parts
    site, workid = parse(url)
    if not site:
        psql(f"update tag_tasks set state='skip' where id={tid}")
        continue
    try:
        d = api(f"/detail/{site}/{workid}")
    except Exception as e:
        psql(f"update tag_tasks set state='failed', err='{str(e)[:80].replace(chr(39),'')}' where id={tid}")
        fail += 1
        continue
    tags = [t for t in (d.get("tags") or []) if isinstance(t, str) and t.strip()]
    tags = list(dict.fromkeys(tags))[:40]
    if not tags:
        psql(f"update tag_tasks set state='notag' where id={tid}")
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
    done_ids.append(tid)
    ok += 1
    if len(pending_sql) >= 10:
        psql(";".join(pending_sql) + ";")
        psql(f"update tag_tasks set state='done' where id in ({','.join(done_ids)})")
        pending_sql.clear()
        done_ids.clear()

if pending_sql:
    psql(";".join(pending_sql) + ";")
if done_ids:
    psql(f"update tag_tasks set state='done' where id in ({','.join(done_ids)})")
print(f"成功 {ok}，无标签/失败 {fail}", flush=True)
