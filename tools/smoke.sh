#!/usr/bin/env bash
# 部署后冒烟（从 redos 经 ssh 到 mx 跑）。退出码 0=全过，1=有失败。
#   tools/smoke.sh
# 环境变量：MX（默认 root@192.168.31.154）、SSH_KEY（默认 /root/.ssh/id_ed25519_master）
set -u
MX=${MX:-root@192.168.31.154}
SSH_KEY=${SSH_KEY:-/root/.ssh/id_ed25519_master}
ssh -i "$SSH_KEY" -o ConnectTimeout=8 -o StrictHostKeyChecking=no "$MX" 'bash -s' <<'REMOTE'
set -u
K=$(cat /root/.komga-api-key)
B=http://127.0.0.1:25600
fail=0
ck() { if [ "$2" = "$3" ]; then echo "PASS  $1 ($3)"; else echo "FAIL  $1 expected=$2 got=$3"; fail=1; fi; }
code() { curl -s -o /dev/null -m 15 -w "%{http_code}" "$@" || true; }
ck root 200 "$(code $B/)"
ck books_list 200 "$(code -X POST -H "X-API-Key: $K" -H 'Content-Type: application/json' -d '{"page":0,"size":20}' $B/api/v1/books/list)"
ck title_search 200 "$(code -X POST -H "X-API-Key: $K" -H 'Content-Type: application/json' -d '{"condition":{"allOf":[{"title":{"operator":"contains","value":"test"}}]},"page":0,"size":1}' $B/api/v1/books/list)"
ck tag_query 200 "$(code -X POST -H "X-API-Key: $K" -H 'Content-Type: application/json' -d '{"condition":{"allOf":[{"tag":{"operator":"is","value":"巨乳"}}]},"page":0,"size":1}' $B/api/v1/books/list)"
BOOK_ID=$(docker exec komga psql -U comic -d komga_pgtest -tAc "select id from book where deleted_date is null order by id limit 1" | tr -d ' ')
ck thumbnail 200 "$(code -H "X-API-Key: $K" "$B/api/v1/books/$BOOK_ID/thumbnail")"
ck queue_stats 200 "$(code -H "X-API-Key: $K" "$B/api/v1/download/native/queue/stats")"
# 只数真正的 ERROR；WARN（如客户端发坏 JSON 的 HttpMessageNotReadableException）不算
ERR=$(docker logs --since 5m komga 2>&1 | grep -cE ' ERROR ' || true)
ck log_errors 0 "$ERR"
exit $fail
REMOTE
