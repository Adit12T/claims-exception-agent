#!/usr/bin/env bash
# Test for upgrade-postgres.sh. Run after smoke-test.sh, on a throwaway stack: it deletes the stack's data.
# Puts the desk's data into a PostgreSQL 17 volume, upgrades, and checks the cases and the audit chain.
set -euo pipefail
cd "$(dirname "$0")/.."
. ./.env
project=$(docker compose config --format json | python3 -c 'import json,sys; print(json.load(sys.stdin)["name"])')
verify() { curl -fs -u "analyst:$CLAIMS_USERS_ANALYST_PASSWORD" http://localhost:8080/audit/verify | python3 -c 'import json,sys; print(json.dumps(json.load(sys.stdin), sort_keys=True))'; }
before=$(verify)
dump=$(mktemp); trap 'rm -f "$dump"' EXIT
docker compose exec -T postgres pg_dump -U claims -d claims --no-owner --no-privileges | sed '/^SET transaction_timeout/d' > "$dump"
docker compose down -v >/dev/null 2>&1

docker run -d --name pg17-seed -e POSTGRES_USER=claims -e POSTGRES_DB=claims -e POSTGRES_PASSWORD="$POSTGRES_PASSWORD" \
  -v "${project}_pgdata:/var/lib/postgresql/data" postgres:17-alpine >/dev/null
for _ in $(seq 60); do docker exec pg17-seed pg_isready -q -h 127.0.0.1 -U claims -d claims && break; sleep 1; done
docker exec -i pg17-seed psql -q -v ON_ERROR_STOP=1 -U claims -d claims < "$dump" >/dev/null
docker stop pg17-seed >/dev/null && docker rm pg17-seed >/dev/null

./docker/upgrade-postgres.sh
if ./docker/upgrade-postgres.sh; then echo "FAIL: a second run must refuse"; exit 1; fi
docker compose up -d --wait >/dev/null 2>&1
after=$(verify)
[ "$before" = "$after" ] && [[ "$after" == *'"intact": true'* ]] || { echo "FAIL: before $before, after $after"; exit 1; }
docker volume inspect "${project}_pgdata" >/dev/null || { echo "FAIL: the old volume is gone"; exit 1; }
echo "ok: upgrade kept the data: $after"
docker volume rm "${project}_pgdata" >/dev/null
