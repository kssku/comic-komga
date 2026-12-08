import re
import subprocess
import sys
import time

PSQL = ["docker", "exec", "-i", "komga", "gosu", "postgres", "psql", "-q", "-d", "komga_pgtest", "-At"]

# wnacg 分类形如「同人誌／漢化」，取 ／ 前的部分作为形式标签
FORM_MAP = {
    # wnacg
    "同人誌": "同人志",
    "單行本": "单行本",
    "雜誌&短篇": "杂志短篇",
    "寫真&Cosplay": "Cosplay写真",
    "韓漫": "韩漫",
    "3D&漫畫": "3D",
    "AI圖集": "CG画集",
    "CG畫集": "CG画集",
    # jm
    "同人": "同人志",
    "單本": "单行本",
    "短篇": "杂志短篇",
    "其他類": "其他形式",
    "English Manga": "欧美漫画",
    "Cosplay": "Cosplay写真",
    "3D": "3D",
    # pica
    "歐美": "欧美漫画",
    "WEBTOON": "韩漫",
}


def psql(sql):
    r = subprocess.run(PSQL + ["-c", sql], capture_output=True, text=True)
    return r.stdout.strip()


def wait_done(site, timeout_min=300):
    end = time.time() + timeout_min * 60
    while time.time() < end:
        pending = psql(
            f"select count(*) from form_crawl where site='{site}' and state in ('new','claimed')"
        )
        try:
            n = int(pending)
        except ValueError:
            n = 0
        if n == 0:
            return True
        print(f"{site}: 剩余 {n}", flush=True)
        time.sleep(60)
    return False


def apply_forms(site):
    rows = psql(
        f"select work_id, category from form_crawl where site='{site}' and state='done' and category <> ''"
    ).splitlines()
    pairs = []
    for line in rows:
        if "|" not in line:
            continue
        wid, cat = line.split("|", 1)
        form = cat.split("／")[0].split("/")[0].strip()
        form = FORM_MAP.get(form) or "其他形式"
        if form:
            pairs.append((wid, "形式:" + form))
    print(f"{site}: 待写标签 {len(pairs)} 条", flush=True)
    if not pairs:
        return 0

    def esc(s):
        return s.replace("'", "''")

    total = 0
    for i in range(0, len(pairs), 2000):
        chunk = pairs[i : i + 2000]
        vals = ",".join(f"('{esc(w)}','{esc(f)}')" for w, f in chunk)
        out = psql(
            "with m(work_id, form) as (values " + vals + ") "
            "insert into series_metadata_tag (series_id, tag) "
            "select distinct b.series_id, m.form "
            "from book b join m on b.url like 'file:/content/" + site + "/%/' || m.work_id || '.cbz' "
            "on conflict do nothing"
        )
        total += len(chunk)
    return total


if __name__ == "__main__":
    site = sys.argv[1] if len(sys.argv) > 1 else "wnacg"
    ok = wait_done(site)
    print(f"{site}: 抓取完成={ok}", flush=True)
    if ok:
        apply_forms(site)
        print(f"{site}: 标签写入完成", flush=True)
