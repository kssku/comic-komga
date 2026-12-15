#!/usr/bin/env bash
# 一条命令构建 / 部署 Komga fork（PG-only 构建）
#
#   tools/build-pg-jar.sh            # 只构建：起临时 codegen PG → 导运行库 schema → gradle bootJar
#   tools/build-pg-jar.sh --deploy   # 构建 + 上传 jar + 备份旧 jar + 重启 komga + 等 200
#
# 依赖：本机 gradle（./gradlew）、docker（本机或 mx 的 docker 均可运行临时 postgres:16）、
#       ssh key /root/.ssh/id_ed25519_master（部署时可改 SSH_KEY）。
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
MX_HOST=${MX_HOST:-192.168.31.154}
MX_USER=${MX_USER:-root}
SSH_KEY=${SSH_KEY:-/root/.ssh/id_ed25519_master}
SSH="ssh -i $SSH_KEY -o ConnectTimeout=8 -o StrictHostKeyChecking=no $MX_USER@$MX_HOST"
SCP="scp -i $SSH_KEY -o StrictHostKeyChecking=no -q"
CODEGEN_NAME=${CODEGEN_NAME:-jooqgen-build}
CODEGEN_PORT=${CODEGEN_PORT:-55432}
GEN_PASS=${GEN_PASS:-genpw}
DEPLOY=0
[ "${1:-}" = "--deploy" ] && DEPLOY=1

cleanup() { $SSH "docker rm -f $CODEGEN_NAME >/dev/null 2>&1 || true" || true; }
trap cleanup EXIT

echo "[1/4] 导出运行库 schema（只读）"
$SSH "set -e
  docker exec komga pg_dump -U postgres -s -d komga_pgtest > /tmp/_codegen_main.sql
  docker exec komga pg_dump -U postgres -s -d komga_tasks  > /tmp/_codegen_tasks.sql
  docker rm -f $CODEGEN_NAME >/dev/null 2>&1 || true
  docker run --rm -d --name $CODEGEN_NAME -e POSTGRES_PASSWORD=$GEN_PASS -p $CODEGEN_PORT:5432 postgres:16 >/dev/null
  for i in \$(seq 1 60); do docker exec $CODEGEN_NAME pg_isready -U postgres -q && break; sleep 1; done
  docker exec $CODEGEN_NAME pg_isready -U postgres -q || { echo 'codegen PG 60s 内没起来'; docker logs --tail 15 $CODEGEN_NAME; exit 1; }
  docker exec $CODEGEN_NAME psql -U postgres -q -c 'create database komga_spike' -c 'create database komga_tasks'
  docker exec -i $CODEGEN_NAME psql -U postgres -q -d komga_spike < /tmp/_codegen_main.sql >/dev/null 2>&1 || true
  docker exec -i $CODEGEN_NAME psql -U postgres -q -d komga_tasks < /tmp/_codegen_tasks.sql >/dev/null 2>&1 || true
  docker exec $CODEGEN_NAME psql -U postgres -d komga_spike -tAc \"select count(*) from information_schema.tables where table_schema='public'\" | head -1
"

echo "[2/4] gradle bootJar（PG codegen）"
cd "$ROOT"
# 先把两个前端的 dist 拷进 resources/public（webuiCopyDist 是 Sync，必须在 nextui 拷贝之前）
# 否则清理过 public 后 jar 里会缺 index-classic.html，经典阅读器 /classic/** 就 404
if [ -d "$ROOT/next-ui/dist" ]; then
  ./gradlew :komga:webuiCopyIndex :komga:nextuiCopyIndex --console=plain
fi
./gradlew :komga:bootJar --console=plain \
  -PkomgaJooqUrl=jdbc:postgresql://$MX_HOST:$CODEGEN_PORT/komga_spike \
  -PkomgaJooqTasksUrl=jdbc:postgresql://$MX_HOST:$CODEGEN_PORT/komga_tasks \
  -PkomgaJooqUser=postgres -PkomgaJooqPass=$GEN_PASS
JAR="$ROOT/komga/build/libs/komga-1.30.1.jar"
[ -f "$JAR" ] || { echo "jar 不存在: $JAR" >&2; exit 1; }
echo "jar: $(ls -l "$JAR" | awk '{print $5}') bytes  $(sha256sum "$JAR" | cut -c1-16)"

if [ "$DEPLOY" = "1" ]; then
  echo "[3/4] 部署到 mx"
  TS=$(date +%Y%m%d-%H%M%S)
  $SCP "$JAR" "$MX_USER@$MX_HOST:/srv/comic-stack/komga/build/komga.jar.new"
  $SSH "set -e
    cd /srv/comic-stack/komga/build
    cp -a komga.jar komga.jar.bak-$TS
    mv komga.jar.new komga.jar
    docker restart komga >/dev/null
    for i in \$(seq 1 80); do
      code=\$(curl -s -o /dev/null -m 3 -w '%{http_code}' http://127.0.0.1:25600/ || true)
      [ \"\$code\" = 200 ] && { echo \"komga UP after \$((i*3))s\"; exit 0; }
      sleep 3
    done
    echo 'komga 未起来，检查 docker logs komga'; exit 1
  "
  echo "[3.5/4] 冒烟"
  "$ROOT/tools/smoke.sh" || { echo "SMOKE FAILED"; exit 1; }
else
  echo "[3/4] 跳过部署（加 --deploy 才会重启 komga）"
fi
echo "[4/4] 完成"
