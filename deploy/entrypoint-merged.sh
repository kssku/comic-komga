#!/bin/bash
# 一个容器里：先起 PostgreSQL（只监听 127.0.0.1），再 exec Komga。
# 容器里的 PG 只服务 Komga 主库，不对外暴露端口。
set -eu
PGDATA=${PGDATA:-/var/lib/postgresql/data}
PORT=${PGPORT:-5432}
# 主库 + tasks + sessions 三个库都在这套内嵌 PG 里（PG 是 Komga 唯一的库）
DBS=${KOMGA_EMBEDDED_DBS:-komga}
DBUSER=${KOMGA_EMBEDDED_USER:-komga}

mkdir -p "$PGDATA" /run/postgresql /var/log/postgresql
chown -R postgres:postgres "$PGDATA" /run/postgresql /var/log/postgresql 2>/dev/null || true

if [ ! -f "$PGDATA/PG_VERSION" ]; then
  echo "[init] 初始化 PostgreSQL 数据目录"
  gosu postgres initdb -D "$PGDATA" --auth-local=trust --auth-host=trust -U postgres >/dev/null
  cat >> "$PGDATA/postgresql.conf" <<CONF
listen_addresses = '127.0.0.1'
port = ${PORT}
max_connections = 50
# 容器内单库、有每日备份：允许崩溃时丢最后若干事务，换取每次写不 fsync
# （Spring Session 每个请求都会写一行，同步提交会明显拖慢 API）
synchronous_commit = off
full_page_writes = on
shared_buffers = 512MB
work_mem = 16MB
maintenance_work_mem = 128MB
effective_cache_size = 1536MB
random_page_cost = 1.1
max_wal_size = 2GB
checkpoint_timeout = 15min
CONF
fi

echo "[boot] 启动 PostgreSQL"
gosu postgres pg_ctl -D "$PGDATA" -l /var/log/postgresql/pg.log -w start
trap 'gosu postgres pg_ctl -D "$PGDATA" -m fast stop >/dev/null 2>&1 || true' EXIT

until gosu postgres psql -q -c 'select 1' >/dev/null 2>&1; do sleep 0.5; done

# 角色与库（幂等）
if ! gosu postgres psql -tAc "select 1 from pg_roles where rolname='${DBUSER}'" | grep -q 1; then
  # 容器内 PG 只服务 Komga，且只监听 127.0.0.1：直接给 superuser，避免恢复/迁移时的属主问题
  gosu postgres psql -q -c "create role \"${DBUSER}\" login superuser createdb password '${DBUSER}'" >/dev/null
fi
for DB in $(echo "$DBS" | tr ',' ' '); do
  if ! gosu postgres psql -tAc "select 1 from pg_database where datname='${DB}'" | grep -q 1; then
    echo "[init] 建库 ${DB}"
    gosu postgres createdb -O "$DBUSER" "$DB"
  fi
done

echo "[boot] 启动 Komga"
exec "$@"
