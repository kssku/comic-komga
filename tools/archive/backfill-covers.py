#!/usr/bin/env python3
# DEPRECATED 2026-12-15: 用 backfill-covers2.py（任务表版，支持并行/幂等重试）；本脚本保留仅作参考
"""回填缺失的封面镜像：调 Komga 的 /native/cover 端点，把字节写进 /covers。

用法（在 mx 上）：python3 tools/backfill-covers.py [数量] [site]
"""
import base64
import hashlib
import os
import subprocess
import sys
import time
import urllib.request

LIMIT = int(sys.argv[1]) if len(sys.argv) > 1 else 200
SITE = sys.argv[2] if len(sys.argv) > 2 else ""
COVERS = "/srv/comic-stack/komga/covers"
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


site_filter = f"and a.site = '{SITE}'" if SITE else ""
EXTRA = os.environ.get("BACKFILL_FILTER", "")
extra_filter = f"and {EXTRA}" if EXTRA else ""
rows = psql(
    "select a.site||chr(9)||a.rel_path||chr(9)||coalesce(nullif(a.volume_id,''), nullif(a.work_id,''))||chr(9)||coalesce(w.cover,'') "
    "  from comic_meta.archive_file a "
    "  left join comic_meta.work w on w.site = a.site and w.work_id = a.work_id "
    "  left join cover_keys c on c.k = left(encode(digest(a.rel_path,'sha256'),'hex'),16) "
    f" where c.k is null and a.site in ('wnacg','jm','pica') {site_filter} "
    "and coalesce(nullif(a.volume_id,''), nullif(a.work_id,'')) is not null "
    f"{extra_filter} "
    f" limit {LIMIT}"
)
print(f"待补封面：{len(rows)}", flush=True)

ok = fail = 0
done_keys = []
def pica_cover_url(raw):
    """pica 的 cover 是 JSON：{"path":"tobeimg/…/<rs:fill:…>/<base64>.jpg"}。

    path 尾段的 base64 里就是**真实图片 URL**（实测解出来走代理 200），
    优先解它；解不出再退化到 storage 域名拼 /static/。
    """
    import base64 as _b64
    try:
        obj = json.loads(raw)
        path = obj.get("path") or ""
    except Exception:
        return None
    if not path:
        return None

    m = re.search(r"/([A-Za-z0-9_-]{20,})\.jpg$", path)
    if m:
        tok = m.group(1)
        try:
            decoded = _b64.urlsafe_b64decode(tok + "=" * (-len(tok) % 4)).decode()
            if decoded.startswith("http"):
                return decoded
        except Exception:
            pass

    for host in ("storage1.picacomic.com", "storage-b.picacomic.com"):
        return f"https://{host}/static/{path}"
    return None


def absolute(u):
    """补全协议：存量里存在 //host/path 这种相对协议写法。"""
    if not u:
        return u
    if u.startswith("//"):
        return "https:" + u
    if not u.startswith("http"):
        return "https://" + u
    return u


def cover_candidates(site, stored):
    """优先用元数据里存的 cover URL（实测仍有效），取不到再走端点。"""
    if not stored:
        return []
    if site == "pica":
        u = pica_cover_url(stored)
        return [absolute(u)] if u else []
    return [absolute(stored)]


for row in rows:
    parts = row.split("\t")
    site, rel_path, cid = parts[0], parts[1], parts[2]
    stored_cover = parts[3] if len(parts) > 3 else ""
    key = hashlib.sha256(rel_path.encode()).hexdigest()[:16]
    shard = key[:2]
    urls = cover_candidates(site, stored_cover)
    if not urls:
        urls = [f"{API}/cover/{site}/{cid}"]
    url = urls[0]
    req = urllib.request.Request(
        url,
        headers={"Authorization": AUTH} if url.startswith(API) else {"User-Agent": "Mozilla/5.0 (Linux; Android 13; Pixel 7)"},
    )
    data = None
    ctype = ""
    try:
        for attempt in range(3):
            try:
                with urllib.request.urlopen(req, timeout=60) as r:
                    data = r.read()
                    ctype = r.headers.get("Content-Type", "")
                break
            except Exception:
                if attempt == 2:
                    raise
                time.sleep(10)
        if not data:
            raise RuntimeError("空响应")
        ext = "webp" if "webp" in ctype else ("png" if "png" in ctype else "jpg")
        d = os.path.join(COVERS, shard)
        os.makedirs(d, exist_ok=True)
        path = os.path.join(d, f"{key}.{ext}")
        with open(path + ".part", "wb") as f:
            f.write(data)
        os.replace(path + ".part", path)
        done_keys.append(key)
        ok += 1
        if len(done_keys) >= 20:
            vals = ",".join(f"('{k}')" for k in done_keys)
            psql(f"insert into cover_keys(k) values {vals} on conflict do nothing")
            done_keys.clear()
    except Exception as e:
        fail += 1
        print(f"  失败 {site}/{cid} ({rel_path[:40]}): {e}", flush=True)
    time.sleep(0.3)

if done_keys:
    vals = ",".join(f"('{k}')" for k in done_keys)
    psql(f"insert into cover_keys(k) values {vals} on conflict do nothing")
print(f"完成：成功 {ok}，失败 {fail}", flush=True)
