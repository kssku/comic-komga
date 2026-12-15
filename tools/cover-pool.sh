#!/bin/bash
# 封面回填持续池：POOL 个 worker 各自循环领任务，直到没有 new（无波次等待，始终满并发）
POOL=${POOL:-64}
BATCH=${BATCH:-60}
worker() {
  local i=$1
  while true; do
    out=$(python3 /root/backfill-covers2.py "$BATCH" </dev/null 2>&1)
    echo "$out" >> "/var/log/backfill-covers-$i.log"
    echo "$out" | grep -q "没有待办任务" && break
    # 整批全失败（多半是 Komga 正在重启）→ 退避 10s，别空转刷 psql
    echo "$out" | grep -q "成功 0，失败" && sleep 10
  done
}
for i in $(seq 1 "$POOL"); do worker "$i" & done
wait
echo "$(date +%F\ %T) pool done"
