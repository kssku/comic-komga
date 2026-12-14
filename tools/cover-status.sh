#!/bin/bash
# 封面回填实时看板（在 mx 上跑；从 redos 用 ssh 调）
#   ssh -i /root/.ssh/id_ed25519_master root@192.168.31.154 /root/cover-status.sh
#   watch -n 5 -t "ssh -i /root/.ssh/id_ed25519_master root@192.168.31.154 /root/cover-status.sh"
# 单次输出；速率用 /tmp/cover-status.last 记录上一次 (epoch, done) 算。

q() { docker exec komga psql -U comic -d komga_pgtest -tAc "$1" 2>/dev/null; }

row=$(q "select count(*) filter (where state='done'), count(*) filter (where state='failed'), count(*) filter (where state='claimed'), count(*) filter (where state='new'), count(*) from cover_tasks")
[ -z "$row" ] && { echo "komga pg 不可用"; exit 1; }
IFS='|' read -r done failed claimed new total <<< "$row"
workers=$(pgrep -f "backfill-covers2.py" | grep -v $$ | wc -l)
pgrep -f "cover-pool.sh" >/dev/null && pool=1 || pool=0
now=$(date +%s)
rate="--"
last=$(cat /tmp/cover-status.last 2>/dev/null)
if [ -n "$last" ]; then
  read -r le ld <<< "$last"
  dt=$((now - le))
  [ "$dt" -gt 0 ] && rate=$(awk -v d=$((done - ld)) -v t=$dt 'BEGIN{printf "%.1f", d/t}')
fi
echo "$now $done" > /tmp/cover-status.last

pct=$(awk -v d="$done" -v t="$total" 'BEGIN{printf "%.1f", (t>0? d*100/t:0)}')
bar_n=$((done * 30 / (total>0?total:1)))
bar=$(printf '%*s' "$bar_n" '' | tr ' ' '#')
eta="--"
if [ "$rate" != "--" ] && [ "$rate" != "0.0" ]; then
  eta=$(awk -v r="$rate" -v rem="$((new + claimed))" 'BEGIN{printf "%dh%02d", int(rem/r/3600), int((rem/r%3600)/60)}')
fi
printf '时间 %s   池进程 %s   worker %s\n' "$(date +%H:%M:%S)" "$pool" "$workers"
echo "done=$(printf '%7d' $done)  failed=$failed  claimed=$claimed  new=$new  total=$total"
printf '进度 %s%% [%s%s]\n' "$pct" "$bar" "$(printf '%*s' $((30-bar_n)) '')"
echo "速率 ${rate}/s   预计剩余 ${eta}"
echo "--- 按源站（done / failed）---"
q "select site||'  done='||count(*) filter (where state='done')||'  failed='||count(*) filter (where state='failed')||'  new='||count(*) filter (where state='new')||'  claimed='||count(*) filter (where state='claimed') from cover_tasks group by site order by 1"
echo "--- 队列 ---"
echo "封面文件 $(find /srv/comic-stack/komga/covers -type f 2>/dev/null | wc -l)   cover_keys $(q 'select count(*) from cover_keys')"
tail -1 /var/log/cover-pool.log 2>/dev/null
