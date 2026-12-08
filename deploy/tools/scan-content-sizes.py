import os
from concurrent.futures import ThreadPoolExecutor

ROOT = "/srv/comic-stack/cd2/media/115open/content"
OUT = "/tmp/sizes_clean.tsv"

paths = []
for dirpath, _, filenames in os.walk(ROOT):
    for f in filenames:
        if f.endswith(".cbz"):
            paths.append(os.path.join(dirpath, f))

print("files:", len(paths), flush=True)
ok = 0


def size_of(p):
    try:
        return os.stat(p).st_size, p
    except OSError:
        return None


with open(OUT, "w") as out, ThreadPoolExecutor(max_workers=64) as ex:
    for r in ex.map(size_of, paths):
        if r:
            out.write(f"{r[0]}\t{r[1]}\n")
            ok += 1
            if ok % 50000 == 0:
                print("done:", ok, flush=True)

print("total:", ok, flush=True)
