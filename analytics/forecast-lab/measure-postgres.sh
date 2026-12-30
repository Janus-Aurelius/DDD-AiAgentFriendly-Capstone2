#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
container="$(docker run -d --rm --network none -e POSTGRES_USER=fixture -e POSTGRES_PASSWORD=disposable-fixture postgres:16-alpine)"
trap 'docker stop "$container" >/dev/null 2>&1 || true' EXIT
for attempt in {1..45}; do
    if docker exec "$container" pg_isready -h 127.0.0.1 -U fixture -d postgres >/dev/null 2>&1; then break; fi
    sleep 1
done
psql_lab() { docker exec -i "$container" psql -X -At -v ON_ERROR_STOP=1 -U fixture -d postgres "$@"; }
psql_lab -c 'SHOW server_version'
for tier in 1 2; do
    echo "tier=$tier"
    psql_lab -c 'CREATE TABLE observed (sku int, day int, recorded int, category int, released bool, held bool, stockout bool, campaign int, supply int, unit_cost int, returns int, sales int)'
    time node analytics/forecast-lab/export.mjs "$tier" | psql_lab -c 'COPY observed FROM STDIN'
    psql_lab <<'SQL'
\timing on
CREATE INDEX ON observed(sku, day);
SELECT count(*), pg_total_relation_size('observed') FROM observed;
SELECT count(*) FROM observed target JOIN observed prior
ON prior.sku=target.sku AND prior.day=target.day-7 AND prior.recorded<=target.day-1
WHERE target.sales IS NOT NULL;
DROP TABLE observed;
SQL
done
