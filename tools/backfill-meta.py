#!/usr/bin/env python3
"""元数据回填（作者 / 发布日期 / 完结状态）：任务表 + SKIP LOCKED。

规则（按源区分语义，别把上传者当作者）：
  - pica : author = 原作作者，chineseTeam = 汉化组；finished -> status；created_at -> release_date
  - jm   : author[] = 画师；addtime -> release_date
  - wnacg: author 字段是**投稿者**，不可用；从标题 [社团 (作者)] 解析，兜底 tags[0]；
           time -> release_date

写入：
  comic_meta.work (author, pub_date, status)
  Komga: book_metadata_author(name, role) / book_metadata.release_date / series_metadata.status
"""
import base64
import json
import re
import subprocess
import sys
import time
import urllib.request
from datetime import datetime, timezone, timedelta

BATCH = int(sys.argv[1]) if len(sys.argv) > 1 else 10
API = "http://127.0.0.1:25600/api/v1/download/native"
CST = timezone(timedelta(hours=8))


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
    import re as _re
    # psql 会把 "UPDATE 20" 这类命令行标签也打进 stdout，必须过滤
    return [l for l in r.stdout.splitlines() if l and not _re.match(r"^(UPDATE|INSERT|DELETE|SELECT|COPY) \d+$", l)]


def api(path, tries=2):
    for i in range(tries):
        try:
            req = urllib.request.Request(API + path, headers={"Authorization": AUTH})
            with urllib.request.urlopen(req, timeout=40) as r:
                return json.loads(r.read().decode())
        except Exception:
            if i == tries - 1:
                raise
            time.sleep(5)


def esc(s):
    return s.replace("'", "''")


BRACKET = re.compile(r"^\s*[\[【]([^\]】]+)[\]】]")
BAD_AUTHOR = re.compile(r"汉化|漢化|翻译|翻譯|無修正|无修正|DL版|DL|中国|中國|中文|掃圖|扫图|修图|嵌字|全彩|重制|合集")


def parse_wnacg_authors(title: str, tags) -> list:
    """wnacg 标题里的 [社团 (作者)] / [作者]；过滤汉化组之类的噪声。"""
    m = BRACKET.match(title or "")
    if m:
        inner = m.group(1).strip()
        # 取括号里的作者名（如果有），否则整个括号
        paren = re.search(r"[(（]([^)）]+)[)）]", inner)
        cand = paren.group(1).strip() if paren else inner
        cand = re.sub(r"[(（].*?[)）]", "", cand).strip()
        if cand and not BAD_AUTHOR.search(cand) and len(cand) <= 40:
            return [cand]
    for t in tags or []:
        if isinstance(t, str) and t.strip() and not BAD_AUTHOR.search(t) and len(t) <= 40:
            return [t.strip()]
    return []


def parse_date(site: str, d: dict):
    if site == "pica":
        return (d.get("pubDate") or "").strip()[:10] or None
    if site == "jm":
        ts = (d.get("addtime") or "").strip()
        if ts.isdigit():
            return datetime.fromtimestamp(int(ts), CST).date().isoformat()
        s = (d.get("adddt") or "").strip()
        return s[:10] if s else None
    if site == "wnacg":
        s = (d.get("time") or "").strip()
        return s[:10] if s else None
    return None


TEAM_RE = re.compile(r"(汉化|漢化|翻译|翻譯|扫图|掃圖|修图|修圖|嵌字)")
# 占位名/描述性串，不当作汉化组
TEAM_PLACEHOLDER = {"不明", "匿名", "未知", "无", "沒", "不明（个人汉化）"}
TEAM_BAD = re.compile(r"个人|個人|重嵌|整合|無修|无修|合作|汉化组合|漢化組合|感谢|感謝")


def teams_for(site: str, d: dict) -> list:
    """汉化组：pica 有专门字段；wnacg 只能从标题括号/tags 里认（含「汉化/漢化/翻譯」的词）。"""
    if site == "pica":
        team = (d.get("chineseTeam") or "").strip()
        if not team:
            return []
        parts = []
        for raw in re.split(r"[、,，+/＆&]", team):
            name = raw.strip().strip("[]【】()（）").strip()
            if 2 <= len(name) <= 30 and name not in TEAM_PLACEHOLDER and not TEAM_BAD.search(name):
                parts.append(name)
        return list(dict.fromkeys(parts))[:4]
    if site == "wnacg":
        out = []
        for m in re.finditer(r"[\[【]([^\]】]+)[\]】]", d.get("title") or ""):
            inner = m.group(1).strip()
            if TEAM_RE.search(inner) and len(inner) <= 30:
                out.append(inner)
        for t in d.get("tags") or []:
            if isinstance(t, str) and TEAM_RE.search(t) and len(t) <= 30 and t not in out:
                out.append(t)
        return out[:2]
    return []


def authors_for(site: str, d: dict) -> list:
    if site == "pica":
        names = []
        a = (d.get("author") or "").strip()
        if a and a not in ("未知", "無", "无", "暂无", "None", "null", "-"):
            names.append(("author", a))
        return names
    if site == "jm":
        raw = d.get("author") or ""
        names = [x.strip() for x in re.split(r"[,\uFF0C]", raw) if x.strip()]
        return [("author", n) for n in names[:5]]
    if site == "wnacg":
        # wnacg 的 author 是投稿者，标题括号里混着汉化组/C76/社团，禁止猜测
        return []
    return []


def status_for(site: str, d: dict):
    if site == "pica":
        return "ENDED" if d.get("finished") is True else "ONGOING"
    return None


SITE = __import__("os").environ.get("BACKFILL_META_SITE", "")
site_cond = f"and site='{SITE}'" if SITE else ""
claimed = psql(
    "update meta_tasks set state='claimed' "
    f"where id in (select id from meta_tasks where state='new' {site_cond} order by id limit %d for update skip locked) "
    "returning id, site, work_id, coalesce(book_ids,''), coalesce(series_ids,'')" % BATCH
)
if not claimed:
    print("没有待办任务", flush=True)
    sys.exit(0)

ok = fail = 0
pending = []
done_ids = []


def flush_pending():
    if pending:
        psql(";".join(pending))
        pending.clear()
    if done_ids:
        psql(f"update meta_tasks set state='done' where id in ({','.join(done_ids)})")
        done_ids.clear()


for row in claimed:
    parts = row.split("|")
    if len(parts) < 5:
        continue
    tid, site, workid, book_ids, series_ids = parts[:5]
    try:
        d = api(f"/detail/{site}/{workid}")
    except Exception as e:
        psql(f"update meta_tasks set state='failed', err='{esc(str(e))[:80]}' where id={tid}")
        fail += 1
        continue

    real_authors = authors_for(site, d)
    teams = teams_for(site, d)
    # comic_meta.work.author 只放真实作者；汉化组只写进 Komga 的作者行（角色区分）
    authors = real_authors + [("汉化组", t) for t in teams]
    pub = parse_date(site, d)
    st = status_for(site, d)
    summary = (d.get("description") or "").strip() if site == "jm" else ""

    stmts = []
    work_sets = []
    if real_authors:
        work_sets.append(f"author='{esc(', '.join(n for _, n in real_authors))}'")
    if pub:
        work_sets.append(f"pub_date='{pub}'")
    if st:
        work_sets.append(f"status='{st}'")
    if summary:
        work_sets.append(f"summary='{esc(summary[:2000])}'")
    if work_sets:
        stmts.append(
            f"update comic_meta.work set {', '.join(work_sets)}, updated_at=now() "
            f"where site='{site}' and work_id='{esc(workid)}'"
        )

    # Komga：作者 / 发布日期写书级，状态写系列级
    try:
        # 取这本书（单行本）或这组书（系列）
        bids = [b for b in book_ids.split(",") if b]
        sids = [s for s in series_ids.split(",") if s]
        if authors:
            pairs = [(bid, n, r) for bid in bids for r, n in authors]
            if pairs:
                vals = ",".join(f"('{esc(b)}','{esc(n)}','{esc(r)}')" for b, n, r in pairs)
                stmts.append(
                    "insert into book_metadata_author (book_id, name, role) "
                    f"values {vals} on conflict do nothing"
                )
        if pub and bids:
            ids = ",".join(f"'{esc(b)}'" for b in bids)
            stmts.append(f"update book_metadata set release_date='{pub}' where book_id in ({ids})")
        if st and sids:
            ids = ",".join(f"'{esc(s)}'" for s in sids)
            stmts.append(f"update series_metadata set status='{st}' where series_id in ({ids})")

        pending.extend(stmts)
        done_ids.append(tid)
        ok += 1
        if len(done_ids) >= 15:
            flush_pending()
    except Exception as e:
        psql(f"update meta_tasks set state='failed', err='{esc(str(e))[:100]}' where id={tid}")
        fail += 1

flush_pending()
print(f"成功 {ok}，失败 {fail}", flush=True)
