#!/usr/bin/env sh
# End-to-end check against the running stack (docker compose up). Reads passwords from .env.
set -eu
cd "$(dirname "$0")/.."
. ./.env
BASE=${BASE:-http://localhost:8080}
post() { curl -s -o /tmp/claims-body -w '%{http_code}' -u "$1" -H "Content-Type: ${4:-application/json}" -X POST "$BASE$2" --data-binary "$3"; }
has() { grep -q "$1" /tmp/claims-body || { echo "FAIL: $2"; cat /tmp/claims-body; exit 1; }; echo "ok: $2"; }
check() { [ "$1" = "$2" ] || { echo "FAIL: $3 (got $1, expected $2)"; cat /tmp/claims-body; exit 1; }; echo "ok: $3"; }

AUTO='{"id":"SMOKE-1","claimId":"CLM-S1","type":"MISSING_NPI","memberId":"M1001","planId":"PLAN-A","providerName":"Lakeside Family Clinic","providerTaxId":"TX-11","providerNpi":"","procedureCode":"C300","serviceDate":"2026-02-10","amount":200.00}'
PEND='{"id":"SMOKE-2","claimId":"CLM-S2","type":"MISSING_NPI","memberId":"M1004","planId":"PLAN-B","providerName":"Old Mill Therapy","providerTaxId":"TX-33","providerNpi":"","procedureCode":"C300","serviceDate":"2026-02-12","amount":90.00}'

check "$(post "analyst:$CLAIMS_USERS_ANALYST_PASSWORD" /cases "$AUTO")" 200 "verified fix submitted"
has '"status":"AUTO_RESOLVED"' "auto-resolved"
check "$(post "lead:$CLAIMS_USERS_LEAD_PASSWORD" /cases "$PEND")" 200 "rejection proposal submitted"
has '"status":"PENDING_APPROVAL"' "waits for approval"
check "$(post "lead:$CLAIMS_USERS_LEAD_PASSWORD" /cases/CASE-SMOKE-2/approve '{}')" 403 "submitter cannot approve own case"
check "$(post "approver:$CLAIMS_USERS_APPROVER_PASSWORD" /cases/CASE-SMOKE-2/approve '{"note":"ok"}')" 200 "second person approves"
check "$(post "analyst:$CLAIMS_USERS_ANALYST_PASSWORD" /intake/x12 "$(cat src/main/resources/static/samples/northgate-837.x12)" text/plain)" 200 "partner X12 file ingested"
has '"claimsRead":10' "ten claims read, three broken claims reported"
check "$(curl -s -o /tmp/claims-body -w '%{http_code}' -X POST -H 'Content-Type: application/json' "$BASE/mcp" -d '{}')" 401 "MCP endpoint needs authentication"
curl -s -D /tmp/claims-headers -o /dev/null "$BASE/"
grep -qi "content-security-policy: default-src 'none'" /tmp/claims-headers && echo "ok: strict CSP on the desk UI" || { echo "FAIL: CSP header"; exit 1; }
curl -s -o /tmp/claims-body -u "analyst:$CLAIMS_USERS_ANALYST_PASSWORD" "$BASE/audit/verify"
has '"intact":true' "audit chain intact in PostgreSQL"
