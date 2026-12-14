#!/usr/bin/env bash
# 身份/键契约对账（在 redos 跑，ssh 到 mx）。退出码 0=全过，1=有失败。
# 对照 docs/CONTRACTS.md；新增契约时在这里加一条 check。
set -u
MX=${MX:-root@192.168.31.154}
SSH_KEY=${SSH_KEY:-/root/.ssh/id_ed25519_master}
ssh -i "$SSH_KEY" -o ConnectTimeout=8 -o StrictHostKeyChecking=no "$MX" 'bash -s' <<'REMOTE'
set -u
q() { docker exec komga psql -U comic -d komga_pgtest -tAc "$1" 2>/dev/null | tr -d ' '; }
fail=0
eq() { # name expected actual
  if [ "$3" = "$2" ]; then echo "PASS  $1 = $3"; else echo "FAIL  $1 expected=$2 actual=$3"; fail=1; fi
}
le() { # name limit actual
  if [ "${3:-999999}" -le "$2" ] 2>/dev/null; then echo "PASS  $1 = $3 (<= $2)"; else echo "FAIL  $1 = $3 (> $2)"; fail=1; fi
}

eq book_id_hash_mismatch 0 "$(q "select count(*) from book b where b.deleted_date is null and b.url ~ '^file:/content/(jm|pica|wnacg)/' and b.id <> encode(digest(substring(b.url from '^file:/content/(.*)\$'),'sha1'),'hex')")"
le books_no_archive 200 "$(q "select count(*) from book b where b.deleted_date is null and b.url ~ '^file:/content/(jm|pica|wnacg)/' and not exists (select 1 from comic_meta.archive_file a where a.rel_path = substring(b.url from '^file:/content/(.*)\$'))")"
eq ready_page_mismatch 0 "$(q "select count(*) from media m join book b on b.id=m.book_id where b.deleted_date is null and m.status='READY' and m.page_count <> (select count(*) from media_page p where p.book_id=m.book_id)")"
eq unknown_with_pages 0 "$(q "select count(*) from media m join book b on b.id=m.book_id where b.deleted_date is null and m.status='UNKNOWN' and exists (select 1 from media_page p where p.book_id=m.book_id)")"
eq pica_cid_bad 0 "$(q "select count(*) from cover_tasks where site='pica' and cid !~ '^[0-9a-f]{24}\$'")"
eq jm_cid_bad 0 "$(q "select count(*) from cover_tasks where site='jm' and cid !~ '^[0-9]+\$'")"

# upload_state.rel（SQLite）↔ book.url（PG）：done 的上传都该能对上已登记的书
python3 - <<'PY'
import sqlite3, subprocess
c = sqlite3.connect("file:/srv/comic-stack/komga/downloads/upload_state.sqlite?mode=ro", uri=True)
done = [r[0] for r in c.execute("select rel from uploads where state='done'")]
# 含软删：书已登记（后来被软删）不算断链；只有「完全没登记过」才算失败
out = subprocess.run(["docker","exec","komga","psql","-U","comic","-d","komga_pgtest","-tAc",
    "select substring(url from '^file:/content/(.*)$') from book where url like 'file:/content/%'"],
    capture_output=True, text=True).stdout
books = set(out.split())
active_out = subprocess.run(["docker","exec","komga","psql","-U","comic","-d","komga_pgtest","-tAc",
    "select substring(url from '^file:/content/(.*)$') from book where deleted_date is null and url like 'file:/content/%'"],
    capture_output=True, text=True).stdout
active = set(active_out.split())
missing = [r for r in done if r not in books]
soft = [r for r in done if r in books and r not in active]
print(("PASS  upload_done_missing = 0" if not missing else f"FAIL  upload_done_missing = {len(missing)} (of {len(done)}) sample={missing[:3]}") + (f"  (soft-deleted: {len(soft)})" if soft else ""))
raise SystemExit(1 if missing else 0)
PY
[ $? -ne 0 ] && fail=1
exit $fail
REMOTE
