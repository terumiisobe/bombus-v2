#!/usr/bin/env bash
# POST form-urlencoded body to /v1/whatsapp/webhook with a valid X-Twilio-Signature.
#
# Required env:
#   BASE_URL          e.g. http://127.0.0.1:18080
#   TWILIO_AUTH_TOKEN disposable token matching the running app
#   TWILIO_PUBLIC_BASE_URL  must match the app's configured public base URL
#
# Required args:
#   --from E.164 phone (with or without whatsapp: prefix)
#   --body message text (may be '' for location pins; the empty Body is still sent and signed)
#
# Optional:
#   --param Key=Value  extra form field, signed and sent (repeatable), e.g.
#                      --param Latitude=-23.55 --param Longitude=-46.63 for a WhatsApp location pin
#   --out PATH   write response body here (also printed to stdout)
#   --headers PATH  write response headers here
set -euo pipefail

SKILL_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SIGN_PY="${SKILL_ROOT}/scripts/sign-twilio.py"

FROM=""
BODY=""
BODY_SET=0
EXTRA_PARAMS=()
OUT=""
HEADERS_OUT=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --from) FROM="${2:?}"; shift 2 ;;
    --body) BODY="${2-}"; BODY_SET=1; shift 2 ;;
    --param)
      [[ "${2-}" == *=* ]] || { echo "--param needs Key=Value" >&2; exit 2; }
      case "$2" in
        From=*|Body=*) echo "--param cannot set From/Body; use --from/--body" >&2; exit 2 ;;
      esac
      EXTRA_PARAMS+=("$2"); shift 2 ;;
    --out) OUT="${2:?}"; shift 2 ;;
    --headers) HEADERS_OUT="${2:?}"; shift 2 ;;
    *) echo "unknown arg: $1" >&2; exit 2 ;;
  esac
done

: "${BASE_URL:?BASE_URL is required}"
: "${TWILIO_AUTH_TOKEN:?TWILIO_AUTH_TOKEN is required}"
: "${TWILIO_PUBLIC_BASE_URL:?TWILIO_PUBLIC_BASE_URL is required}"
: "${FROM:?--from is required}"
if [[ "$BODY_SET" -ne 1 ]]; then
  echo "--body is required (use --body '' for location-only pins)" >&2
  exit 2
fi

if [[ "$FROM" != whatsapp:* ]]; then
  FROM="whatsapp:${FROM}"
fi

PATH_SUFFIX="/v1/whatsapp/webhook"
SIGNED_URL="${TWILIO_PUBLIC_BASE_URL%/}${PATH_SUFFIX}"
TARGET_URL="${BASE_URL%/}${PATH_SUFFIX}"

SIGN_ARGS=(--param "From=${FROM}" --param "Body=${BODY}")
CURL_FORM=(--data-urlencode "From=${FROM}" --data-urlencode "Body=${BODY}")
for kv in "${EXTRA_PARAMS[@]+"${EXTRA_PARAMS[@]}"}"; do
  SIGN_ARGS+=(--param "$kv")
  CURL_FORM+=(--data-urlencode "$kv")
done

SIGNATURE="$(
  python3 "$SIGN_PY" \
    --auth-token "$TWILIO_AUTH_TOKEN" \
    --url "$SIGNED_URL" \
    "${SIGN_ARGS[@]}"
)"

TMP_BODY="$(mktemp)"
TMP_HDRS="$(mktemp)"
trap 'rm -f "$TMP_BODY" "$TMP_HDRS"' EXIT

HTTP_CODE="$(
  curl -sS -o "$TMP_BODY" -D "$TMP_HDRS" -w '%{http_code}' \
    -X POST "$TARGET_URL" \
    -H "Content-Type: application/x-www-form-urlencoded" \
    -H "X-Twilio-Signature: ${SIGNATURE}" \
    "${CURL_FORM[@]}"
)"

echo "HTTP ${HTTP_CODE}" >&2
if [[ -n "$HEADERS_OUT" ]]; then
  mkdir -p "$(dirname "$HEADERS_OUT")"
  cp "$TMP_HDRS" "$HEADERS_OUT"
fi
if [[ -n "$OUT" ]]; then
  mkdir -p "$(dirname "$OUT")"
  cp "$TMP_BODY" "$OUT"
fi
cat "$TMP_BODY"
echo
exit 0
