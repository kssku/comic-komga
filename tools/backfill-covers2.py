#!/usr/bin/env python3
"""封面回填（任务表版）：从 cover_tasks 抢占任务，避免每个 worker 全表扫描。

一次性建表见 cover_tasks.sql；本脚本只处理 state='new' 的任务。

用法：python3 backfill-covers2.py [每批数量]
"""
import base64
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import urllib.request

BATCH = int(sys.argv[1]) if len(sys.argv) > 1 else 25
COVERS = "/srv/comic-stack/komga/covers"
# 2026-12-15：NAS mihomo 的 img-lb 负载均衡组（round-robin 30+ 节点）入口是 7920；
# 7890 是默认混合口，实测对 mx 502/超时（一直在用错误入口）。7920 实测 204/1.5s。
# 备选单节点池（mx imgfetch.py 同款）：7911/7912/7913/7901/7903。
PROXIES = [
    "http://192.168.31.125:7920",  # img-lb 轮询池（首选）
    "http://192.168.31.125:7901",  # SG Ls2
    "http://192.168.31.125:7912",  # TW Ms
    "http://192.168.31.125:7913",  # TW Ls
]
_proxy_idx = 0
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


# 2026-12-15：mangrab 容器已下线（env 取不到造成 AUTH 为空 → 401），改用 Komga API Key
API_KEY = open("/root/.komga-api-key", encoding="utf-8").read().strip()
AUTH = None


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


def absolute(u):
    if not u:
        return u
    if u.startswith("//"):
        return "https:" + u
    if not u.startswith("http"):
        return "https://" + u
    return u


def pica_cover_url(raw):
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
            decoded = base64.urlsafe_b64decode(tok + "=" * (-len(tok) % 4)).decode()
            if decoded.startswith("http"):
                return decoded
        except Exception:
            pass
    return f"https://storage1.picacomic.com/static/{path}"


# wnacg 死域名 → 现行域名的 host 重写（路径结构三套域名完全一致，只换 host 就能救回存量）
def rewrite_wnacg_host(url):
    if not url:
        return []
    u = absolute(url)
    # 去掉历史数据里的 "https:https:" / "https:////" 脏前缀
    u = re.sub(r"https:(?:https:)+", "https:", u)
    u = re.sub(r"https:///+", "https://", u)
    # 统一到现行 wnimg1.ru，按 t1~t3 轮换给出候选
    m = re.search(r"://(?:t\d+\.)?(wnacgimg\.date|wnacg\.download|wnimg1\.ru|qy0\.ru)(/.*)$", u)
    if not m:
        return [u]
    path = m.group(2)
    return [f"https://t{n}.wnimg1.ru{path}" for n in (3, 1, 2)]


# jm 封面图床是公开 URL，路径 /media/albums/{aid}.jpg，host 每次请求轮换
def jm_cover_urls(cid):
    hosts = [
        "cdn-msp3.jmdanjonproxy.vip",
        "cdn-msp.jmapiproxy1.cc",
        "cdn-msp2.jmapiproxy1.cc",
        "cdn-msp3.jmapiproxy3.cc",
    ]
    return [f"https://{h}/media/albums/{cid}.jpg" for h in hosts]


def candidates(site, stored):
    if not stored:
        if site == "jm":
            return jm_cover_urls  # 占位，见下方 jm 特判
        return []
    if site == "pica":
        u = pica_cover_url(stored)
        return [u] if u else []
    if site == "wnacg":
        return rewrite_wnacg_host(stored)
    return [absolute(stored)]


def fetch(url, use_auth, proxy=False, timeout=15):
    global _proxy_idx
    headers = {"X-API-Key": API_KEY} if use_auth else {"User-Agent": "Mozilla/5.0 (Linux; Android 13; Pixel 7)"}
    if proxy:
        # 轮询负载均衡池，避免单出口被 wnacg 限速
        p = PROXIES[_proxy_idx % len(PROXIES)]
        _proxy_idx += 1
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({"https": p, "http": p}))
    else:
        opener = urllib.request.build_opener()
    req = urllib.request.Request(url, headers=headers)
    try:
        with opener.open(req, timeout=timeout) as r:
            body = r.read()
            # 空 body（如 jm 端点偶发 200 空响应）按失败处理，别写空文件
            if not body:
                return None, None
            return body, r.headers.get("Content-Type", "")
    except urllib.error.HTTPError as e:
        # 403/404 直接当失败，不重试不等待
        return None, None
    except Exception:
        return None, None


claimed = psql(
    "update cover_tasks set state='claimed' "
    # 调度：先把快的源站（jm/wnacg，图床直连）做完，pica（端点 ~10s/张）最后跑
    "where id in (select id from cover_tasks where state='new' order by (site='pica'), id limit %d for update skip locked) "
    "returning id, site, rel_path, cid, coalesce(stored_cover,'')" % BATCH
)
if not claimed:
    print("没有待办任务", flush=True)
    sys.exit(0)

ok = fail = 0
done_keys = []
done_ids = []
failed_rows = []


def flush_failed():
    if not failed_rows:
        return
    vals = ",".join(f"({tid},'{str(err)[:100].replace(chr(39), chr(39) * 2)}')" for tid, err in failed_rows)
    psql(f"update cover_tasks ct set state='failed', err = v.err from (values {vals}) as v(id, err) where ct.id = v.id")
    failed_rows.clear()
for row in claimed:
    parts = row.split("|", 4)
    if len(parts) < 5:
        print(f"跳过异常任务行: {row[:60]}", flush=True)
        continue
    tid, site, rel_path, cid, stored = parts
    key = hashlib.sha256(rel_path.encode()).hexdigest()[:16]
    # 存量 URL 优先；都失败时用端点兜底（端点会走 detail/首图，能救回仍在线但换过图的作品）
    # pica 存量 cover 指向的图片已被源站删除（解码 URL 也 404），直接走端点
    if site == "jm":
        # jm 封面是公开图床 URL，直接抓，绕开端点（端点 detail 空导致 200 空 body）
        # 直连实测可用；死 aid 图床返回 200 空 body，直接换 host 快速判失败，不再走代理重试
        urls = jm_cover_urls(cid)[:2]
    else:
        urls = ([] if site == "pica" else candidates(site, stored)) + [f"{API}/cover/{site}/{cid}"]
    proxy_modes = (False,) if site == "jm" else (False, True)
    data = ctype = None
    for i, url in enumerate(urls):
        is_api = url.startswith(API)
        # 本地 API 不走代理（127.0.0.1 通过代理必失败），并给足超时：
        # pica 端点内部要走 detail + 取图，实测单次 9s，64 路并发下 15s 不够会误判失败
        for use_proxy in ((False,) if is_api else proxy_modes):
            try:
                payload, ct = fetch(url, is_api, proxy=use_proxy, timeout=90 if is_api else 15)
                if payload:
                    data, ctype = payload, ct
                    break
            except Exception:
                continue
        if data:
            break
    try:
        if not data:
            raise RuntimeError("取图失败")
        ext = "webp" if "webp" in (ctype or "") else ("png" if "png" in (ctype or "") else "jpg")
        d = os.path.join(COVERS, key[:2])
        os.makedirs(d, exist_ok=True)
        path = os.path.join(d, f"{key}.{ext}")
        with open(path + ".part", "wb") as f:
            f.write(data)
        os.replace(path + ".part", path)
        done_keys.append(key)
        done_ids.append(tid)
        ok += 1
        if len(done_ids) >= 40:
            vals = ",".join(f"('{k}')" for k in done_keys)
            psql(f"insert into cover_keys(k) values {vals} on conflict do nothing")
            psql(f"update cover_tasks set state='done' where id in ({','.join(done_ids)})")
            done_ids.clear()
            done_keys.clear()
    except Exception as e:
        fail += 1
        failed_rows.append((tid, str(e)[:100]))
        if len(failed_rows) >= 30:
            flush_failed()

if done_ids:
    psql(f"update cover_tasks set state='done' where id in ({','.join(done_ids)})")
if done_keys:
    vals = ",".join(f"('{k}')" for k in done_keys)
    psql(f"insert into cover_keys(k) values {vals} on conflict do nothing")
flush_failed()
print(f"成功 {ok}，失败 {fail}", flush=True)
