import re, pathlib, shutil

SRC = pathlib.Path('/srv/repos/GitHub/comic-komga/komga/src/flyway/resources/db/migration/sqlite')
DST = pathlib.Path('/tmp/komga_pg_migrations')
if DST.exists():
    shutil.rmtree(DST)
DST.mkdir(parents=True)

# PG 保留字：SQLite 里是普通标识符，PG 里必须加引号
RESERVED = ['USER']

# Flyway 占位符在裸 psql 里不会展开（M0 阶段手工代入 application.yml 的默认值）
PLACEHOLDERS = {
    '${library-file-hashing}': 'true',
    '${library-scan-startup}': 'false',
    '${delete-empty-collections}': 'true',
    '${delete-empty-read-lists}': 'true',
}

# SQLite fts5 虚拟表：Komga 后来已经在 V20210805174355 里整体移除，
# PG 侧直接跳过这一对迁移（建+删），不影响最终 schema。
SKIP_FILES = {
    'V20210727102041__full_text_search.sql',
    'V20210805174355__remove_full_text_search.sql',
}


def unquote_identifiers(text: str) -> str:
    # SQLite 大小写不敏感、PG 里加引号就变成精确大写 —— 除 USER 外一律去引号，
    # 让 PG 折成小写（jOOQ 生成代码会按实际 schema 适配）。
    def repl(m):
        ident = m.group(1)
        return f'"{ident}"' if ident in RESERVED else ident.lower()

    return re.sub(r'"([A-Za-z_][A-Za-z0-9_]*)"', repl, text)


def rewrite_rowid_delete(text: str) -> str:
    # SQLite 的 ROWID 去重写法在 PG 里没有对应物，改成 ctid 自比较的写法
    pattern = re.compile(
        r'delete\s+from\s+(\w+)\s+where\s+ROWID\s+not\s+in\s*\(\s*select\s+min\(rowid\)\s+from\s+\1\s+group\s+by\s+([^)]+)\)',
        re.I | re.S,
    )
    def repl(m):
        table, cols = m.group(1), [c.strip() for c in m.group(2).split(',')]
        match = ' and '.join(f'a.{c}=b.{c}' for c in cols)
        return f'delete from {table} a using {table} b where {match} and a.ctid > b.ctid'
    return pattern.sub(repl, text)


def quote_reserved(text: str) -> str:
    for word in RESERVED:
        text = re.sub(rf'(?<!["A-Za-z_]){word}(?![A-Za-z_"])', f'"{word}"', text)
    text = text.replace('CURRENT_"USER"', 'CURRENT_USER')
    return text


def translate(sql: str) -> str:
    # SQLite 的 PRAGMA 在 PG 里非法
    lines = [ln for ln in sql.splitlines() if not ln.strip().upper().startswith('PRAGMA')]
    text = '\n'.join(lines)
    text = re.sub(r'\bdatetime\b', 'timestamp', text, flags=re.I)
    text = re.sub(r'\bblob\b', 'bytea', text, flags=re.I)
    text = re.sub(r'\bint8\b', 'bigint', text, flags=re.I)
    text = re.sub(r'\bCOLLATE NOCASE\b', 'COLLATE "C"', text, flags=re.I)
    # boolean 列上的 SQLite 整数默认值
    text = re.sub(r'(\bboolean\b[^,\n]*?DEFAULT\s+)0\b', r'\1false', text, flags=re.I)
    text = re.sub(r'(\bboolean\b[^,\n]*?DEFAULT\s+)1\b', r'\1true', text, flags=re.I)
    for k, v in PLACEHOLDERS.items():
        text = text.replace(k, v)
    text = rewrite_rowid_delete(text)
    # boolean 列的比较：SQLite 写 =1，PG 要 =true
    text = re.sub(r'\b(COMPLETED|SELECTED)\b\s*=\s*1\b', r'\1 = true', text)
    text = re.sub(r'\b(COMPLETED|SELECTED)\b\s*=\s*0\b', r'\1 = false', text)
    text = unquote_identifiers(text)
    return quote_reserved(text)


files = sorted(SRC.glob('*.sql'))
written = 0
for f in files:
    if f.name in SKIP_FILES:
        continue
    (DST / f.name).write_text(translate(f.read_text()))
    written += 1
print(f'translated {written}/{len(files)} files (skipped {len(SKIP_FILES)}) -> {DST}')
