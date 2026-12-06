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
        if ident == 'C':
            return '"C"'  # COLLATE "C" 必须保留引号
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
        # 大小写不敏感（SQLite 里 user/USER 是同一张表），但绕开 current_user
        text = re.sub(
            rf'(?<!current_)(?<!["A-Za-z_]){word}(?![A-Za-z_"])',
            f'"{word}"',
            text,
            flags=re.I,
        )
    return text



# PG 里不需要「整表重建」：直接删列即可（SQLite 没这能力才重建）
USER_ROLES_PG = """CREATE TABLE USER_ROLE
(
    USER_ID varchar NOT NULL,
    ROLE    varchar NOT NULL,
    PRIMARY KEY (USER_ID, ROLE),
    FOREIGN KEY (USER_ID) REFERENCES "USER" (ID)
);

insert into USER_ROLE select id, 'ADMIN' from "USER" where role_admin = true;
insert into USER_ROLE select id, 'KOREADER_SYNC' from "USER" where role_admin = true;
insert into USER_ROLE select id, 'FILE_DOWNLOAD' from "USER" where role_file_download = true;
insert into USER_ROLE select id, 'PAGE_STREAMING' from "USER" where role_page_streaming = true;
insert into USER_ROLE select id, 'KOBO_SYNC' from "USER" where role_kobo_sync = true;

ALTER TABLE "USER"
    DROP COLUMN ROLE_ADMIN,
    DROP COLUMN ROLE_FILE_DOWNLOAD,
    DROP COLUMN ROLE_PAGE_STREAMING,
    DROP COLUMN ROLE_KOBO_SYNC;
"""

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
    # 所有 ROLE_* 都是 boolean 列（SQLite 里写 =1）
    text = re.sub(r'\b(ROLE_[A-Z_]+)\b\s*=\s*1\b', r'\1 = true', text)
    text = re.sub(r'\b(ROLE_[A-Z_]+)\b\s*=\s*0\b', r'\1 = false', text)
    text = re.sub(r'\b(COMPLETED|SELECTED|ADMIN|ADULT)\b\s*=\s*1\b', r'\1 = true', text)
    text = re.sub(r'\b(COMPLETED|SELECTED|ADMIN|ADULT)\b\s*=\s*0\b', r'\1 = false', text)
    # SQLite 允许双引号当字符串字面量（"SIDECAR" 是值，不是列名）
    text = re.sub(r'"SIDECAR"', "'SIDECAR'", text)
    # SQLite 的 main. 前缀在 PG 里没有对应 schema
    text = re.sub(r'\bmain\.', '', text)
    # SQLite 的 randomblob(n) → PG 的 decode(md5(random()::text), 'hex')
    # SQLite hex(randomblob(n)) 生成 32 位十六进制文本；PG 用 md5(random()::text)
    text = re.sub(r'hex\(\s*randomblob\([^)]*\)\s*\)', 'md5(random()::text)', text, flags=re.I)
    text = re.sub(r'randomblob\([^)]*\)', 'md5(random()::text)', text, flags=re.I)
    # INSERT ... SELECT <col>, "UPPER_STRING" ：SQLite 把双引号当字符串字面量
    text = re.sub(r'(select\s+[^,\n]+,\s*)"([A-Z][A-Z0-9_]+)"', lambda m: f"{m.group(1)}'{m.group(2)}'", text, flags=re.I)
    text = unquote_identifiers(text)
    return quote_reserved(text)


files = sorted(SRC.glob('*.sql'))
written = 0
for f in files:
    if f.name in SKIP_FILES:
        continue
    if f.name == 'V20250108115503__user_roles.sql':
        # SQLite 的整表重建 → PG 直接删列
        (DST / f.name).write_text(USER_ROLES_PG)
        written += 1
        continue
    (DST / f.name).write_text(translate(f.read_text()))
    written += 1
print(f'translated {written}/{len(files)} files (skipped {len(SKIP_FILES)}) -> {DST}')
