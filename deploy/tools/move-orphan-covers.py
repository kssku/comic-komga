import hashlib
import os
import shutil

COVERS = "/srv/comic-stack/komga/covers"
TRASH = "/srv/comic-stack/komga/covers-orphans"
EXTS = ("jpg", "jpeg", "png", "webp")

books = []
for line in open("/tmp/books.tsv", encoding="utf-8"):
    parts = line.rstrip("\n").split("\t")
    if len(parts) == 3:
        books.append(parts)

keys = set()
ids = set()
for bid, sid, url in books:
    rel = url[len("file:/content/"):]
    keys.add(hashlib.sha256(rel.encode()).hexdigest()[:16])
    ids.add(bid)

moved = 0
bytes_moved = 0
for root, dirs, names in os.walk(COVERS):
    shard = os.path.basename(root)
    if shard == "covers":
        continue
    dest_dir = os.path.join(TRASH, shard)
    for n in names:
        stem = n.rsplit(".", 1)[0]
        if stem in keys or stem in ids:
            continue
        src = os.path.join(root, n)
        os.makedirs(dest_dir, exist_ok=True)
        try:
            bytes_moved += os.path.getsize(src)
            shutil.move(src, os.path.join(dest_dir, n))
            moved += 1
        except OSError:
            pass
        if moved % 50000 == 0:
            print("moved:", moved, flush=True)

print("moved:", moved, "bytes:", bytes_moved, f"({bytes_moved/2**30:.1f} GiB)", flush=True)
