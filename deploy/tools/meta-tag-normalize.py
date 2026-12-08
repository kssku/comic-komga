import json, subprocess, sys, unicodedata
import opencc

c = opencc.OpenCC('t2s')

def norm(s: str) -> str:
    s = c.convert(unicodedata.normalize('NFKC', s))
    s = s.strip().strip('[]【】()（）').strip()
    s = ' '.join(s.split())
    return s

rows = []
for line in open('/tmp/meta_tags.tsv', encoding='utf-8'):
    p = line.rstrip('\n').split('\t')
    if len(p) == 4:
        rows.append((int(p[0]), p[1], p[2], int(p[3])))

print("tag 行:", len(rows))

# 同义词对：moegirl 503 + 手工 10
pairs = []
mg = json.load(open('/tmp/moegirl_full.json'))
ours = set()
for _, _, name, _ in rows:
    ours.add(norm(name))
for s, t in mg.items():
    ns, nt = norm(s), norm(t)
    if ns in ours and ns != nt:
        pairs.append((ns, nt))
manual = [('牛头人','NTR'),('百合花园','百合'),('耽美花园','耽美'),('后宫闪光','后宫'),
          ('CI后宫','后宫'),('便器后宫','后宫'),('强暴集团','强暴'),('出轨癖','出轨'),
          ('剧情向','剧情'),('复仇向','复仇')]
pairs += manual
# 传递闭包
alias = {}
for a, b in pairs:
    alias.setdefault(a, b)
    for x, y in list(alias.items()):
        if y == a and x != b:
            alias[x] = b
def final(x):
    seen = set()
    while x in alias and x not in seen:
        seen.add(x); x = alias[x]
    return x

# 按 (site, key) 选语料最多的写法作规范名
best = {}
for tid, site, name, cnt in rows:
    key = (site, norm(name).lower())
    cur = best.get(key)
    if cur is None or cnt > cur[3] or (cnt == cur[3] and tid < cur[0]):
        best[key] = (tid, site, name, cnt)

idmap = []   # old_id, site, canonical_name
creates = set()
for tid, site, name, cnt in rows:
    key = (site, norm(name).lower())
    canonical_row = best[key]
    target_name = norm(canonical_row[2])
    # 同义词归并
    tgt = final(target_name)
    if tgt != target_name:
        target_name = tgt
        creates.add((site, target_name))
    if target_name != name:
        idmap.append((tid, site, target_name))

print("需改名的 tag 行:", len(idmap), "；需新建的同义词目标:", len(creates))
json.dump([idmap, sorted(creates)], open('/tmp/meta_tagmap.json', 'w'), ensure_ascii=False)
