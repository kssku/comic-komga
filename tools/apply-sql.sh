#!/usr/bin/env bash
# 在 mx 的 komga 内嵌 PG 上执行一个 SQL 文件（不构建 jar）。用法: tools/apply-sql.sh path.sql
set -euo pipefail
FILE=${1:?usage: tools/apply-sql.sh <file.sql>}
MX_HOST=${MX_HOST:-192.168.31.154}
SSH_KEY=${SSH_KEY:-/root/.ssh/id_ed25519_master}
DB=${DB:-komga_pgtest}
ssh -i "$SSH_KEY" -o ConnectTimeout=8 -o StrictHostKeyChecking=no "root@$MX_HOST" \
  "docker exec -i komga psql -U comic -d $DB -v ON_ERROR_STOP=1 -f -" < "$FILE"
