#!/usr/bin/env bash
set -euo pipefail

PSQL="docker exec -i komga gosu postgres psql -q -d komga_pgtest"
PREFIX="/srv/comic-stack/cd2/media/115open/content"

$PSQL -c "drop table if exists staging_sizes; create table staging_sizes(size bigint, path text);"

cat /tmp/sizes_clean.tsv | $PSQL -c "copy staging_sizes (size, path) from stdin"

$PSQL -c "update book b set file_size = s.size
          from staging_sizes s
          where b.url = 'file:' || replace(s.path, '$PREFIX', '/content')
            and coalesce(b.file_size, 0) = 0"

$PSQL -Atc "select '已补大小: ' || count(*) from book where coalesce(file_size,0) > 0"
$PSQL -Atc "select '仍为 0: ' || count(*) from book where coalesce(file_size,0) = 0"
$PSQL -Atc "select '总字节: ' || pg_size_pretty(sum(file_size)::bigint) from book"

$PSQL -c "drop table staging_sizes"
