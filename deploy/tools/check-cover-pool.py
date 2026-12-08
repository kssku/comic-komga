import hashlib
import os
import sys

COVERS = "/srv/comic-stack/komga/covers"
EXTS = ("jpg", "jpeg", "png", "webp")

books = []
for line in open("/tmp/books.tsv", encoding="utf-8"):
    parts = line.rstrip("\n").split("\t")
    if len(parts) == 3:
        books.append(parts)

print("books:", len(books), flush=True)

def key_of(url):
    rel = url[len("file:/content/"):]
    return hashlib.sha256(rel.encode()).hexdigest()[:16]

existing = set()
has_cover = 0
missing = []
series_has = {}
zeros = 0
for bid, sid, url in books:
    k = key_of(url)
    hit = None
    shard = os.path.join(COVERS, k[:2])
    for ext in EXTS:
        p = os.path.join(shard, f"{k}.{ext}")
        if os.path.isfile(p):
            hit = p
            break
    if hit:
        has_cover += 1
        series_has[sid] = True
        try:
            if os.path.getsize(hit) == 0:
                zeros += 1
        except OSError:
            pass
    else:
        missing.append((bid, sid, url))

print("books with cover:", has_cover, "missing:", len(missing), "zero-byte covers:", zeros, flush=True)

all_series = set(sid for _, sid, _ in books)
print("series total:", len(all_series), "series without any cover:", len(all_series - set(series_has)), flush=True)

from collections import Counter

print("missing by site:", Counter(u.split("/content/")[1].split("/")[0] for _, _, u in missing))

with open("/tmp/missing_covers.tsv", "w", encoding="utf-8") as f:
    for bid, sid, url in missing:
        f.write(f"{bid}\t{sid}\t{url}\n")

files = 0
orphans = 0
key_set = set(key_of(u) for _, _, u in books)
for root, _, names in os.walk(COVERS):
    for n in names:
        files += 1
        if n.endswith(".tmp") or n.endswith(".part"):
            continue
        key = n.split(".")[0]
        if key not in key_set:
            orphans += 1
print("cover files:", files, "orphan files:", orphans, flush=True)

# 复核：缺失的书是否能用 legacy(bookId) 封面兜底
legacy_ok = 0
still = []
for bid, sid, url in missing:
    shard = os.path.join(COVERS, bid[:2])
    if any(os.path.isfile(os.path.join(shard, f"{bid}.{e}")) for e in EXTS):
        legacy_ok += 1
    else:
        still.append((bid, sid, url))
print("missing resolved by legacy id key:", legacy_ok, "still missing:", len(still), flush=True)

book_ids = set(bid for bid, _, _ in books)
keys = set(key_of(u) for _, _, u in books)
real_orphans = 0
orphan_bytes = 0
for root, _, names in os.walk(COVERS):
    for n in names:
        if n.endswith(".tmp") or n.endswith(".part"):
            continue
        stem = n.rsplit(".", 1)[0]
        if stem not in keys and stem not in book_ids:
            real_orphans += 1
            try:
                orphan_bytes += os.path.getsize(os.path.join(root, n))
            except OSError:
                pass
print("real orphan files:", real_orphans, "bytes:", orphan_bytes, f"({orphan_bytes/2**30:.1f} GiB)", flush=True)

with open("/tmp/missing_covers.tsv", "w", encoding="utf-8") as f:
    for bid, sid, url in still:
        f.write(f"{bid}\t{sid}\t{url}\n")
