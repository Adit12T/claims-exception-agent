#!/usr/bin/env bash
# Copies the data of the local stack from PostgreSQL 17 (volume pgdata) to PostgreSQL 19 (volume pgdata19).
# It only reads the old volume and never deletes it. Run it once, before the first `docker compose up` with version 19.
set -euo pipefail
cd "$(dirname "$0")/.."
project=$(docker compose config --format json | python3 -c 'import json,sys; print(json.load(sys.stdin)["name"])')
old=${project}_pgdata
helper=${project}-postgres17-upgrade
umask 077
dump=$(mktemp)
trap 'rm -f "$dump"; docker rm -f "$helper" >/dev/null 2>&1 || true' EXIT
new_sql() { docker compose exec -T postgres psql -q -v ON_ERROR_STOP=1 -U claims -d claims "$@"; }
count="select (select count(*) from exception_case) || ' cases, ' || (select count(*) from audit_log) || ' audit entries'"

docker volume inspect "$old" >/dev/null 2>&1 || { echo "No PostgreSQL 17 data found ($old). Nothing to do."; exit 0; }
docker compose rm -sf agent postgres >/dev/null 2>&1   # nothing may write during the copy
docker compose up -d --wait postgres >/dev/null 2>&1
tables=$(new_sql -At -c "select count(*) from information_schema.tables where table_schema = 'public'")
[ "$tables" = 0 ] || { echo "PostgreSQL 19 already has data. Nothing was changed."; exit 1; }

docker run -d --name "$helper" -v "$old:/var/lib/postgresql/data" postgres:17-alpine >/dev/null
for _ in $(seq 60); do docker exec "$helper" pg_isready -q -h 127.0.0.1 -U claims -d claims && break; sleep 1; done
docker exec "$helper" pg_dump -U claims -d claims --no-owner --no-privileges > "$dump"
before=$(docker exec "$helper" psql -At -U claims -d claims -c "$count")
new_sql --single-transaction < "$dump" >/dev/null
after=$(new_sql -At -c "$count")
[ "$before" = "$after" ] || { echo "The copy is not complete: $before in 17, $after in 19."; exit 1; }
echo "Copied: $after."
echo "Now run: docker compose up -d --build --wait"
echo "The old data is still in the volume $old. When you no longer need it: docker volume rm $old"
