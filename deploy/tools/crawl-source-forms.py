import base64
import json
import subprocess
import sys
import threading
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor

API = "http://127.0.0.1:25600/api/v1/download/native"


def env(key):
    with open("/srv/comic-stack/compose/.env", encoding="utf-8") as f:
        for line in f:
            if line.startswith(key + "="):
                return line.split("=", 1)[1].strip()
    return ""


AUTH = "Basic " + base64.b64encode(f"{env('KOMGA_USER')}:{env('KOMGA_PASS')}".encode()).decode()
PSQL = ["docker", "exec", "-i", "komga", "gosu", "postgres", "psql", "-q", "-d", "komga_pgtest", "-At"]

lock = threading.Lock()
stats = {"ok": 0, "fail": 0}


def psql(sql):
    r = subprocess.run(PSQL + ["-c", sql], capture_output=True, text=True)
    return r.stdout.strip()


def esc(s):
    return s.replace("'", "''")


def fetch(site, work_id):
    url = f"{API}/detail/{site}/{work_id}"
    req = urllib.request.Request(url, headers={"Authorization": AUTH})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=45) as r:
                d = json.loads(r.read().decode())
            cat = d.get("category") or ""
            if isinstance(cat, dict):
                cat = cat.get("title") or ""
            return (site, work_id, str(cat), None)
        except Exception as e:
            if attempt == 2:
                return (site, work_id, None, type(e).__name__)
            time.sleep(1.5 * (attempt + 1))


def batch_update(rows):
    good = [(s, w, c) for s, w, c, e in rows if c]
    bad = [(s, w, e or "empty") for s, w, c, e in rows if not c]
    if good:
        vals = ",".join(f"('{esc(s)}','{esc(w)}','{esc(c)}')" for s, w, c in good)
        psql(
            "update form_crawl f set category=v.c, state='done', err=null "
            f"from (values {vals}) as v(site, work_id, c) "
            "where f.site=v.site and f.work_id=v.work_id"
        )
    if bad:
        vals = ",".join(f"('{esc(s)}','{esc(w)}','{esc(e)}')" for s, w, e in bad)
        psql(
            "update form_crawl f set state='failed', err=v.e "
            f"from (values {vals}) as v(site, work_id, e) "
            "where f.site=v.site and f.work_id=v.work_id"
        )
    with lock:
        stats["ok"] += len(good)
        stats["fail"] += len(bad)
        done = stats["ok"] + stats["fail"]
        if done % 2000 == 0:
            print(f"progress ok={stats['ok']} fail={stats['fail']}", flush=True)


def main():
    site = sys.argv[1] if len(sys.argv) > 1 else "wnacg"
    workers = int(sys.argv[2]) if len(sys.argv) > 2 else 12
    total = int(psql(f"select count(*) from form_crawl where site='{site}'"))
    print(f"start {site}: total={total} workers={workers}", flush=True)
    while True:
        ids = psql(
            f"select work_id from form_crawl where site='{site}' and state='new' order by work_id limit 400"
        ).splitlines()
        ids = [x for x in ids if x]
        if not ids:
            break
        marks = ",".join(f"'{esc(i)}'" for i in ids)
        psql(f"update form_crawl set state='claimed' where site='{site}' and work_id in ({marks})")
        with ThreadPoolExecutor(max_workers=workers) as ex:
            rows = list(ex.map(lambda i: fetch(site, i), ids))
        batch_update(rows)
    print(f"done {site}: ok={stats['ok']} fail={stats['fail']}", flush=True)


if __name__ == "__main__":
    main()
