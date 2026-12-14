#!/usr/bin/env python3
"""直接补媒体分析：读 zip 中央目录，写 media / media_page / book.file_size。

为什么要自己写：Komga 自带的 analyzeAndPersist 走 4 线程也只有 ~0.7 本/秒，
52 万本要跑 9 天；这里只读 zip 目录（不读图片内容），12 线程约 30+ 本/秒。

用法：analyze_books.py [--workers 12] [--limit 0] [--dry-run]
断点：处理完 media.status 变 READY，重跑自动跳过。
"""
import argparse
import os
import re
import subprocess
import sys
import threading
import time
import zipfile
from queue import Queue

BASE = "/srv/comic-stack/cd2/media/115open/content"
PSQL = ["docker", "exec", "-i", "komga", "gosu", "postgres", "psql", "-d", "komga_pgtest", "-q", "-v", "ON_ERROR_STOP=1", "-f", "-"]
IMG_EXT = {".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".png": "image/png", ".webp": "image/webp", ".gif": "image/gif"}
LOG = "/var/log/analyze_books.log"
lock = threading.Lock()
stat = {"ok": 0, "fail": 0, "pages": 0}


def log(msg):
    with lock:
        with open(LOG, "a", encoding="utf-8") as f:
            f.write(f"{time.strftime('%F %T')} {msg}\n")
        print(msg, flush=True)


def natkey(name):
    return [int(t) if t.isdigit() else t.lower() for t in re.split(r"(\d+)", name)]


def esc(s):
    return s.replace("'", "''")


def build_sql(book_id, path):
    try:
        st = os.stat(path)
        with zipfile.ZipFile(path) as z:
            entries = [i for i in z.infolist() if not i.is_dir() and os.path.splitext(i.filename)[1].lower() in IMG_EXT]
    except Exception as e:
        return None, f"{type(e).__name__}: {e}"
    if not entries:
        return None, "no images"
    entries.sort(key=lambda i: natkey(i.filename))
    values = []
    for n, e in enumerate(entries, 1):
        mt = IMG_EXT[os.path.splitext(e.filename)[1].lower()]
        values.append(f"('{esc(e.filename)}','{mt}',{n},'{book_id}','',{e.file_size})")
    sql = [
        # 只在 UNKNOWN 时更新：若 Komga 自己先把这本书分析成 READY，就别覆盖（内部不打架）
        f"UPDATE media SET status='READY', media_type='application/vnd.comicbook+zip', page_count={len(entries)}, last_modified_date=now() WHERE book_id='{book_id}' AND status='UNKNOWN';",
        "INSERT INTO media_page(file_name, media_type, number, book_id, file_hash, file_size) VALUES "
        + ",".join(values) + " ON CONFLICT (book_id, number) DO NOTHING;",
        f"UPDATE book SET file_size={st.st_size}, file_last_modified=to_timestamp({int(st.st_mtime)}) WHERE id='{book_id}';",
    ]
    return "\n".join(sql), None


def worker(q, dry):
    while True:
        item = q.get()
        if item is None:
            q.task_done()
            return
        book_id, url = item
        path = BASE + url.removeprefix("file:/content")
        sql, err = build_sql(book_id, path)
        if sql is None:
            with lock:
                stat["fail"] += 1
            log(f"FAIL {book_id} {err} {path[-50:]}")
        elif dry:
            with lock:
                stat["ok"] += 1
        else:
            p = subprocess.run(PSQL, input=sql, capture_output=True, text=True, timeout=300)
            with lock:
                if p.returncode == 0:
                    stat["ok"] += 1
                    stat["pages"] += sql.count("),(") + 1
                else:
                    stat["fail"] += 1
                    log(f"SQLFAIL {book_id} {p.stderr[:150]}")
        q.task_done()


def fetch(after, limit):
    sql = ("select b.id, b.url from book b join media m on m.book_id=b.id "
           f"where m.status='UNKNOWN' and b.deleted_date is null and b.id > '{after}' order by b.id limit {limit};")
    out = subprocess.run(["docker", "exec", "komga", "gosu", "postgres", "psql", "-d", "komga_pgtest", "-At", "-F", "|", "-c", sql],
                         capture_output=True, text=True, timeout=300).stdout
    return [tuple(l.split("|", 1)) for l in out.splitlines() if "|" in l]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--workers", type=int, default=12)
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()
    log(f"开始 workers={args.workers} limit={args.limit} dry={args.dry_run}")
    t0 = time.time()
    q = Queue(maxsize=args.workers * 4)
    threads = [threading.Thread(target=worker, args=(q, args.dry_run), daemon=True) for _ in range(args.workers)]
    for t in threads:
        t.start()
    cursor = ""
    done = 0
    while True:
        rows = fetch(cursor, 500)
        if not rows:
            break
        for r in rows:
            q.put(r)
        cursor = rows[-1][0]
        done += len(rows)
        while q.qsize() > args.workers * 2:
            time.sleep(1)
        if done % 5000 < 500:
            el = time.time() - t0
            log(f"进度 {done} 已处理={stat['ok']} 失败={stat['fail']} {done/el:.1f}/s")
        if args.limit and done >= args.limit:
            break
    q.join()
    for _ in threads:
        q.put(None)
    el = time.time() - t0
    log(f"结束 ok={stat['ok']} fail={stat['fail']} pages={stat['pages']} 用时={int(el)}s {stat['ok']/max(el,1):.1f}/s")


if __name__ == "__main__":
    main()
