#!/usr/bin/env sh
# Creates .env (git-ignored, mode 600) with random passwords for the local stack.
# Run once before `docker compose up`. Existing values are kept.
set -eu
cd "$(dirname "$0")/.."
touch .env
chmod 600 .env
rand() { head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n'; }
for name in CLAIMS_USERS_ANALYST_PASSWORD CLAIMS_USERS_APPROVER_PASSWORD CLAIMS_USERS_LEAD_PASSWORD POSTGRES_PASSWORD; do
  grep -q "^$name=" .env || echo "$name=$(rand)" >> .env
done
echo "Passwords are in .env (not committed). Users: analyst, approver, lead."
