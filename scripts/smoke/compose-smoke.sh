#!/usr/bin/env bash
# Smoke test for the Compose stack: one operator token, one transaction through the gateway, and the status
# until it settles. It proves the gateway, the transaction service, the outbox, Kafka and the payment saga in one
# pass. It needs the app profile and a settled transaction, so it exits non-zero on the first failure.
#
#   JWT_SECRET=... AUTH_OPERATOR_USERNAME=ops.alice AUTH_OPERATOR_PASSWORD_HASH='...' \
#     docker compose --profile app up -d
#   BASE_URL=http://localhost:8080 OPERATOR_USERNAME=ops.alice OPERATOR_PASSWORD=... \
#     scripts/smoke/compose-smoke.sh
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
OPERATOR_USERNAME="${OPERATOR_USERNAME:-ops.alice}"
OPERATOR_PASSWORD="${OPERATOR_PASSWORD:-}"
POLL_ATTEMPTS="${POLL_ATTEMPTS:-30}"
POLL_SECONDS="${POLL_SECONDS:-2}"

if [ -z "$OPERATOR_PASSWORD" ]; then
  echo "FAIL: OPERATOR_PASSWORD is not set" >&2
  exit 1
fi

json_field() {
  # First string field with this name from a JSON body. Enough for the two flat responses used here.
  printf '%s' "$1" | sed -E "s/.*\"$2\":\"([^\"]+)\".*/\1/"
}

echo "1/4 token from $BASE_URL"
TOKEN=$(curl -sS -X POST "$BASE_URL/api/v1/auth/token" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"$OPERATOR_USERNAME\",\"password\":\"$OPERATOR_PASSWORD\"}")
case "$TOKEN" in
  *'"accessToken"'*) ;;
  *) echo "FAIL: no access token: $TOKEN" >&2; exit 1 ;;
esac
TOKEN=$(json_field "$TOKEN" accessToken)
echo "    token received (${#TOKEN} characters)"

echo "2/4 create one transaction through the gateway"
IDEMPOTENCY_KEY="smoke-$(date +%s)-$RANDOM"
CREATED=$(curl -sS -X POST "$BASE_URL/api/v1/transactions" \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -H "Idempotency-Key: $IDEMPOTENCY_KEY" \
  -d '{"customerId":"3f6b1c2e-8a4d-4f6a-9c1e-2b7d5a0e9c31","amount":2500.00,"currency":"INR","paymentMethod":"UPI"}')
case "$CREATED" in
  *'"id"'*) ;;
  *) echo "FAIL: the transaction was not created: $CREATED" >&2; exit 1 ;;
esac
ID=$(json_field "$CREATED" id)
REFERENCE=$(json_field "$CREATED" transactionRef)
echo "    created $REFERENCE ($ID)"

echo "3/4 wait for a terminal status"
STATUS="CREATED"
for _ in $(seq 1 "$POLL_ATTEMPTS"); do
  BODY=$(curl -sS "$BASE_URL/api/v1/transactions/$ID" -H "Authorization: Bearer $TOKEN")
  STATUS=$(printf '%s' "$BODY" | grep -o '"status":"[A-Z]*"' | head -1 | sed -E 's/"status":"([A-Z]*)"/\1/')
  case "$STATUS" in
    SUCCESS|FAILED) break ;;
  esac
  sleep "$POLL_SECONDS"
done

echo "4/4 check the outcome"
echo "    final status: $STATUS"
case "$STATUS" in
  SUCCESS|FAILED) echo "PASS: $REFERENCE settled as $STATUS" ;;
  *) echo "FAIL: $REFERENCE stayed $STATUS" >&2; exit 1 ;;
esac
