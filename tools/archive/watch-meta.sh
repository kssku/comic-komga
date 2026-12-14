#!/bin/bash
# 元数据回填看门狗：所有源 new=0 时退出；worker 死光时自动重启
set -u

SSH="ssh -i /root/.ssh/id_ed25519_master -o BatchMode=yes -o ConnectTimeout=10 root@192.168.31.154"
Q() {
  $SSH "docker exec komga gosu postgres psql -d komga_pgtest -Atc \"select string_agg(site||':'||n, ' ') from (select site, count(*) filter (where state='new') as n from meta_tasks group by site order by site) x\"" 2>/dev/null
}

prev=-1
stalls=0
round=0
while :; do
  round=$((round + 1))
  out=$(Q || true)
  if [ -z "${out:-}" ]; then
    echo "[$(date +%H:%M)] 查询失败"
    sleep 300
    continue
  fi
  total=0
  for kv in $out; do
    total=$((total + ${kv#*:}))
  done
  workers=$($SSH "pgrep -fc backfill-meta.py || true" 2>/dev/null | tr -d '[:space:]')
  echo "[$(date +%H:%M)] round=$round new[$out] total=$total workers=${workers:-?}"

  if [ "$total" = "0" ]; then
    echo "META_BACKFILL_DONE all_sites_new=0"
    exit 0
  fi

  if [ "${workers:-0}" = "0" ] || [ "${workers:-0}" = "" ]; then
    echo "[$(date +%H:%M)] worker 全没了，重启"
    $SSH "nohup bash /tmp/launch_meta3.sh 6 jm 3 wnacg > /tmp/meta_add.out 2>&1 &" >/dev/null 2>&1 || true
    $SSH "nohup bash /tmp/launch_meta3.sh 16 pica > /tmp/meta_pica.out 2>&1 &" >/dev/null 2>&1 || true
  fi

  if [ "$total" = "$prev" ]; then
    stalls=$((stalls + 1))
  else
    stalls=0
  fi
  prev=$total
  if [ "$stalls" -ge 20 ]; then
    echo "META_BACKFILL_STALLED total=$total"
    exit 2
  fi
  sleep 300
done
