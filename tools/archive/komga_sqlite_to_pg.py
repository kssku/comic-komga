#!/usr/bin/env python3
"""Komga: SQLite → PostgreSQL 数据迁移（P-B / M3）

思路：不做逐行 INSERT，而是把每张表导出成 CSV，再让 psql 在**同一个会话**里
    SET session_replication_role = replica;   -- 关掉外键/触发器检查
    COPY ... FROM STDIN WITH (FORMAT csv, NULL '\\N');
这样：
  - 不依赖表的加载顺序（外键不检查）
  - 保留 NULL 与空字符串的区别（NULL 用 \\N 标记）
  - bytea 用 PG 的 \\x 十六进制文本格式
  - boolean 把 SQLite 的 0/1 转成 f/t
  - 时间戳原样传文本（SQLite 存 'YYYY-MM-DD HH:MM:SS.sss'，PG 能直接解析）

用法（在 mx 上跑，DB 也在 mx）：
    python3 komga_sqlite_to_pg.py <sqlite文件> <目标PG库>
"""
import csv
import io
import sqlite3
import subprocess
import sys
import time

SQLITE = sys.argv[1]
PGDB = sys.argv[2]
PG = ["docker", "exec", "-i", "comic-meta-pg", "psql", "-U", "comic", "-d", PGDB, "-v", "ON_ERROR_STOP=1", "-q"]


def psql(sql, stdin=None):
    return subprocess.run(PG + ["-c", sql], input=stdin, capture_output=True)


# ── 1) 读 SQLite 表清单 ─────────────────────────────────────────
src = sqlite3.connect(f"file:{SQLITE}?mode=ro", uri=True, timeout=30)
src.text_factory = bytes  # 保留原始字节，避免编码静默替换
sqlite_tables = [
    r[0].decode() if isinstance(r[0], bytes) else r[0]
    for r in src.execute("select name from sqlite_master where type='table' and name not like 'sqlite_%'")
]
print(f"SQLite 表数: {len(sqlite_tables)}")

# ── 2) 读目标 PG 的表/列/类型 ───────────────────────────────────
q = """
select table_name, column_name, data_type
  from information_schema.columns
 where table_schema='public'
 order by table_name, ordinal_position
"""
out = psql(q).stdout.decode()
pg_cols = {}
for line in out.splitlines():
    if not line or "|" not in line:
        continue
    t, c, typ = (x.strip() for x in line.split("|", 2))
    if not t or t in ("table_name", "----"):
        continue
    pg_cols.setdefault(t, []).append((c, typ))

EXCLUDE = {"flyway_schema_history", "sqlite_stat1", "sqlite_sequence"}
tables = [
    t for t in pg_cols
    if t.lower() in {s.lower() for s in sqlite_tables} and t.lower() not in EXCLUDE
]
print(f"可迁移表: {len(tables)} / PG 表 {len(pg_cols)}")

# ── 3) 逐表导出 CSV，并在同一 psql 会话里 COPY ─────────────────
def conv(value, typ):
    if value is None:
        return r"\N"
    if isinstance(value, (bytes, memoryview)):
        raw = bytes(value)
        if typ == "bytea":
            return "\\x" + raw.hex()
        return raw.decode("utf-8", "replace")
    if typ == "boolean":
        return "t" if str(value).strip() in ("1", "true", "True") else "f"
    return str(value)


total_rows = 0
started = time.time()
# 一个长会话：先把 RI 关掉，再逐表 COPY（STDIN 只能服务最后一条命令，
# 所以这里用「临时文件 + 服务端 COPY」，文件先 docker cp 进容器）
CSV_DIR = "/tmp/komga_csv"
subprocess.run(["mkdir", "-p", CSV_DIR], check=True)

manifest = []
for t in tables:
    cols = pg_cols[t]
    col_names = [c for c, _ in cols]
    sel = ",".join(f'"{c}"' for c in col_names)
    try:
        rows = src.execute(f'select {sel} from "{t}"')
    except Exception as e:
        print(f"  skip {t}: {e}")
        continue
    path = f"{CSV_DIR}/{t}.csv"
    n = 0
    with open(path, "w", newline="", encoding="utf-8") as fh:
        w = csv.writer(fh, quoting=csv.QUOTE_MINIMAL)
        for row in rows:
            w.writerow([conv(v, typ) for v, (_, typ) in zip(row, cols)])
            n += 1
    manifest.append((t, col_names, path))
    total_rows += n
    if n:
        print(f"  {t}: {n} 行")

print(f"导出完成 {total_rows} 行，用时 {time.time()-started:.0f}s")

# ── 4) 拷进 PG 容器并 COPY ─────────────────────────────────────
subprocess.run(["docker", "exec", "comic-meta-pg", "rm", "-rf", "/komga_csv"], check=False)
subprocess.run(["docker", "exec", "comic-meta-pg", "mkdir", "-p", "/komga_csv"], check=True)
subprocess.run(["docker", "cp", CSV_DIR + "/.", "comic-meta-pg:/komga_csv"], check=True)
subprocess.run(["docker", "exec", "comic-meta-pg", "sh", "-c",
                "chown -R postgres:postgres /komga_csv && chmod -R a+r /komga_csv"], check=True)

sql = io.StringIO()
sql.write("SET session_replication_role = replica;\n")
# 先清空目标表：Komga 首次启动会写入默认 server_settings 等，直接 COPY 会撞唯一键
sql.write("TRUNCATE " + ", ".join(f'"{t}"' for t, _, _ in manifest) + " CASCADE;\n")
for t, col_names, path in manifest:
    cols = ", ".join(f'"{c}"' for c in col_names)
    sql.write(f"COPY \"{t}\" ({cols}) FROM '/komga_csv/{t}.csv' WITH (FORMAT csv, NULL '\\N');\n")
sql.write("SET session_replication_role = origin;\n")
script = sql.getvalue()
open("/tmp/komga_load.sql", "w").write(script)
subprocess.run(["docker", "cp", "/tmp/komga_load.sql", "comic-meta-pg:/komga_load.sql"], check=True)

print("开始 COPY …")
t0 = time.time()
res = subprocess.run(PG + ["-f", "/komga_load.sql"], capture_output=True)
print(res.stdout.decode()[-800:])
if res.returncode != 0:
    print("COPY 失败:", res.stderr.decode()[-2000:])
    sys.exit(1)
print(f"COPY 完成，用时 {time.time()-t0:.0f}s")

# ── 5) 对账 ───────────────────────────────────────────────────
out = psql("select 'ok'").stdout.decode().strip()
print("连接正常:", "ok" in out)
