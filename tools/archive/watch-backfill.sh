#!/bin/bash
# 封面回填看门狗（在 redos 上跑，通过 ssh 轮询 mx）
# - 每 3 分钟查一次 cover_tasks
# - 没有 new 任务且至少完成过 → 正常退出 0
# - worker 全死了但还有任务 → 自动重启
# - 连续 10 轮没有进展 → 退出 2（卡死）
set -u

SSH="ssh -i /root/.ssh/id_ed25519_master -o BatchMode=yes -o ConnectTimeout=10 root@192.168.31.154"
Q() {
  $SSH "docker exec komga gosu postgres psql -d komga_pgtest -Atc \"select coalesce(sum(case when state='new' then 1 else 0 end),0)||','||coalesce(sum(case when state='done' then 1 else 0 end),0)||','||coalesce(sum(case when state='failed' then 1 else 0 end),0) from cover_tasks\"" 2>/dev/null
}

prev=-1
stalls=0
round=0
while :; do
  round=$((round + 1))
  out=$(Q || true)
  if [ -z "${out:-}" ]; then
    echo "[$(date +%H:%M)] 查询失败（mx 不可达？）"
    sleep 180
    continue
  fi
  new=$(echo "$out" | cut -d, -f1)
  done_n=$(echo "$out" | cut -d, -f2)
  failed=$(echo "$out" | cut -d, -f3)
  workers=$($SSH "pgrep -fc backfill-covers2.py || true" 2>/dev/null | tr -d '[:space:]')
  echo "[$(date +%H:%M)] round=$round new=$new done=$done_n failed=$failed workers=${workers:-?}"

  if [ "$new" = "0" ]; then
    echo "COVER_BACKFILL_DONE new=0 done=$done_n failed=$failed"
    exit 0
  fi

  if [ "${workers:-0}" = "0" ] || [ "${workers:-0}" = "" ]; then
    echo "[$(date +%H:%M)] worker 全没了，重启"
    $SSH "nohup bash /tmp/launch_covers4.sh 8 > /tmp/launch4.out 2>&1 &" >/dev/null 2>&1 || true
  fi

  if [ "$new" = "$prev" ]; then
    stalls=$((stalls + 1))
  else
    stalls=0
  fi
  prev=$new
  if [ "$stalls" -ge 10 ]; then
    echo "COVER_BACKFILL_STALLED new=$new done=$done_n"
    exit 2
  fi
  sleep 180
done
