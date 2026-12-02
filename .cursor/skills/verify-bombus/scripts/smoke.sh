#!/usr/bin/env bash
# One-shot smoke: launch -> doctor -> deterministic checks (no seeded user needed) -> cleanup.
# Checks: health, signature-reject, not-linked. Cleanup always runs (trap).
# Prints a PASS/FAIL table and exits non-zero if any step FAILs.
#
# Needs the same preconditions as launch.sh (.env.verify, Java 21, Maven, Postgres/Docker).
# Env passthrough: SERVER_PORT, POSTGRES_PORT, ENV_FILE, ...
set -euo pipefail

SKILL_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SCRIPTS="${SKILL_ROOT}/scripts"
ARTIFACTS="${SKILL_ROOT}/artifacts/smoke"

export RUN_ID="${RUN_ID:-smoke-$(date -u +%Y%m%dT%H%M%SZ)-$$}"
META="${SKILL_ROOT}/runs/${RUN_ID}/meta.env"
MARKER="${SKILL_ROOT}/runs/${RUN_ID}/started_compose"
mkdir -p "$ARTIFACTS"

NAMES=()
RESULTS=()
FAILED=0

record() { # name PASS|FAIL detail
  NAMES+=("$1")
  RESULTS+=("$2  $3")
  if [[ "$2" != "PASS" ]]; then FAILED=1; fi
}

print_table() {
  echo
  echo "verify-bombus smoke (RUN_ID=${RUN_ID})"
  printf '%-18s %s\n' "STEP" "RESULT"
  printf '%-18s %s\n' "------------------" "------"
  local i
  for i in "${!NAMES[@]}"; do
    printf '%-18s %s\n' "${NAMES[$i]}" "${RESULTS[$i]}"
  done
  echo
  if [[ "$FAILED" -eq 0 ]]; then echo "SMOKE: PASS"; else echo "SMOKE: FAIL"; fi
}

cleanup() {
  local rc=$?
  set +e
  # Always attempt teardown of this run only (explicit RUN_ID, never CURRENT).
  if [[ -f "$META" || -f "$MARKER" ]]; then
    if "${SCRIPTS}/cleanup.sh" "$RUN_ID" >"${ARTIFACTS}/cleanup.log" 2>&1; then
      record cleanup PASS ""
    else
      record cleanup FAIL "see artifacts/smoke/cleanup.log"
    fi
  else
    record cleanup PASS "nothing started"
  fi
  # A crash before the table was due (e.g. launch aborted) must still read as FAIL.
  if [[ "$rc" -ne 0 ]]; then FAILED=1; fi
  print_table
  if [[ "$FAILED" -ne 0 ]]; then exit 1; fi
  exit 0
}
trap cleanup EXIT

# 1. launch
if "${SCRIPTS}/launch.sh" >"${ARTIFACTS}/launch.log" 2>&1; then
  record launch PASS ""
else
  record launch FAIL "see artifacts/smoke/launch.log"
  exit 1
fi

# 2. doctor
if "${SCRIPTS}/doctor.sh" "$RUN_ID" >"${ARTIFACTS}/doctor.log" 2>&1; then
  record doctor PASS ""
else
  record doctor FAIL "see artifacts/smoke/doctor.log"
  exit 1
fi

set -a
# shellcheck disable=SC1090
source "$META"
set +a

# 3. health
HEALTH="$(curl -fsS "${BASE_URL}/health" 2>/dev/null || true)"
echo "$HEALTH" >"${ARTIFACTS}/health.json"
if [[ "$HEALTH" == *'"status":"UP"'* || "$HEALTH" == *'"status": "UP"'* ]]; then
  record health PASS ""
else
  record health FAIL "got: ${HEALTH:-empty}"
fi

# 4. signature reject (missing header -> 403)
CODE="$(curl -sS -o "${ARTIFACTS}/signature-reject.body" -w '%{http_code}' -X POST "${BASE_URL}/v1/whatsapp/webhook" \
  -H 'Content-Type: application/x-www-form-urlencoded' \
  --data 'From=whatsapp:%2B15550009999&Body=oi' || true)"
if [[ "$CODE" == "403" ]]; then
  record signature-reject PASS "HTTP 403"
else
  record signature-reject FAIL "expected 403, got ${CODE}"
fi

# 5. not-linked (valid signature, unknown phone -> fixed support reply)
"${SCRIPTS}/post-webhook.sh" --from '+15550009999' --body 'oi' \
  --out "${ARTIFACTS}/not-linked.xml" --headers "${ARTIFACTS}/not-linked.headers.txt" \
  >/dev/null 2>"${ARTIFACTS}/not-linked.stderr" || true
if grep -q 'HTTP 200' "${ARTIFACTS}/not-linked.stderr" \
  && grep -q 'Não encontrei uma conta vinculada a este número' "${ARTIFACTS}/not-linked.xml" 2>/dev/null; then
  record not-linked PASS "HTTP 200 + support reply"
else
  record not-linked FAIL "see artifacts/smoke/not-linked.*"
fi
