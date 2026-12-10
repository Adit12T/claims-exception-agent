#!/usr/bin/env sh
# Fails when a tracked file looks like it holds a secret. Standard tools only (git, grep); no third-party code.
set -eu
cd "$(dirname "$0")/.."
PATTERNS='AKIA[0-9A-Z]{16}|-----BEGIN [A-Z ]*PRIVATE KEY-----|gh[pousr]_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{60,}|sk-[A-Za-z0-9_-]{32,}|xox[abprs]-[A-Za-z0-9-]{10,}|AIza[0-9A-Za-z_-]{35}|(password|passwd|secret|api[_-]?key|token)[[:space:]]*[:=][[:space:]]*["'"'"']?[A-Za-z0-9+/_-]{12,}'
# Placeholders and test-only values are allowed; anything else fails the build.
ALLOW='not-set|test-only|-pass-123|\$\{|example|changeme|placeholder'
FILES=$(git ls-files --cached --others --exclude-standard | grep -v -E '^(scripts/secret-scan\.sh)$' || true)
HITS=$(printf '%s\n' "$FILES" | xargs -r grep -n -I -i -E "$PATTERNS" 2>/dev/null | grep -v -E "$ALLOW" || true)
if [ -n "$HITS" ]; then
  echo "Possible secrets found:"; echo "$HITS"; exit 1
fi
[ -z "$(git ls-files .env)" ] || { echo ".env is tracked"; exit 1; }
echo "secret scan: no findings in $(printf '%s\n' "$FILES" | wc -l) files"
