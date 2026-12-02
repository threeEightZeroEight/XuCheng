#!/usr/bin/env bash
#
# End-to-end demo for the Xucheng durable task service.
#
# Usage:
#   ./scripts/demo.sh                 # against http://localhost:8080
#   BASE_URL=http://host:port ./scripts/demo.sh
#
# Requires: curl, python3. The server must be running with the "local" profile
# (fault injection enabled). Every scenario prints the observed result so the
# run can be captured directly into a demo recording.

set -uo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="$BASE_URL/api/v1"

jget() {
  python3 -c '
import sys, json
data = json.load(sys.stdin)
for part in sys.argv[1].split("."):
    if part:
        data = data[part]
print("" if data is None else data)
' "$1"
}

create_task() {
  local key="$1" body="$2"
  curl -s -X POST "$API/tasks" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: $key" \
    -d "$body"
}

get_task() { curl -s "$API/tasks/$1"; }

wait_terminal() {
  local id="$1" timeout="${2:-40}" waited=0 status=""
  while [ "$waited" -lt "$timeout" ]; do
    status=$(get_task "$id" | jget status)
    case "$status" in
      SUCCEEDED|FAILED|CANCELLED) echo "$status"; return 0 ;;
    esac
    sleep 1
    waited=$((waited + 1))
  done
  echo "$status"
}

hr() { printf '%s\n' "------------------------------------------------------------"; }

echo "Xucheng demo against $BASE_URL"
hr

# 1) Normal task -------------------------------------------------------------
echo "[1] Normal task: submit -> poll -> result"
KEY="demo-normal-$RANDOM"
RESP=$(create_task "$KEY" '{"taskType":"research_report","payload":{"topic":"Java 后端任务恢复机制","sections":["现状","方案","风险"]},"options":{"maxAttempts":3}}')
ID=$(printf '%s' "$RESP" | jget taskId)
echo "    taskId = $ID"
STATUS=$(wait_terminal "$ID")
echo "    final status = $STATUS"
get_task "$ID" | python3 -c "import sys,json;d=json.load(sys.stdin);print('    reportId =',(d.get('result') or {}).get('reportId'));print('    title    =',(d.get('result') or {}).get('title'))"
hr

# 2) Idempotency -------------------------------------------------------------
echo "[2] Idempotency: same key + same payload returns the same task"
BODY='{"taskType":"research_report","payload":{"topic":"幂等键演示","sections":["现状"]},"options":{"maxAttempts":3}}'
KEY="demo-idem-$RANDOM"
FIRST=$(create_task "$KEY" "$BODY")
FIRST_ID=$(printf '%s' "$FIRST" | jget taskId)
SECOND=$(create_task "$KEY" "$BODY")
SECOND_ID=$(printf '%s' "$SECOND" | jget taskId)
echo "    first taskId  = $FIRST_ID"
echo "    second taskId = $SECOND_ID"
echo "[2b] Same key + different payload is rejected with 409"
CODE=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$API/tasks" \
  -H "Content-Type: application/json" -H "Idempotency-Key: $KEY" \
  -d '{"taskType":"research_report","payload":{"topic":"不同的主题","sections":["x"]}}')
echo "    HTTP status = $CODE (expected 409)"
hr

# 3) commitThenTimeout -------------------------------------------------------
echo "[3] commitThenTimeout: side effect committed, response times out, retry dedups"
KEY="demo-timeout-$RANDOM"
RESP=$(create_task "$KEY" '{"taskType":"research_report","payload":{"topic":"副作用幂等","sections":["现状"]},"options":{"maxAttempts":3,"demo":{"step":"save_report","commitThenTimeout":true}}}')
ID=$(printf '%s' "$RESP" | jget taskId)
STATUS=$(wait_terminal "$ID" 60)
echo "    taskId = $ID, final status = $STATUS"
echo "    events:"
curl -s "$API/tasks/$ID/events?limit=50" | python3 -c "import sys,json;d=json.load(sys.stdin);[print('      -',e['type']) for e in reversed(d['items'])]"
hr

# 4) failPermanent -----------------------------------------------------------
echo "[4] failPermanent: non-retryable business error -> FAILED"
KEY="demo-failperm-$RANDOM"
RESP=$(create_task "$KEY" '{"taskType":"research_report","payload":{"topic":"永久失败","sections":["现状"]},"options":{"maxAttempts":3,"demo":{"step":"save_report","failPermanent":true}}}')
ID=$(printf '%s' "$RESP" | jget taskId)
STATUS=$(wait_terminal "$ID")
echo "    taskId = $ID, final status = $STATUS"
get_task "$ID" | python3 -c "import sys,json;d=json.load(sys.stdin);print('    errorCode =',d.get('errorCode'))"
hr

# 5) crashAfterStep ----------------------------------------------------------
echo "[5] crashAfterStep: simulate worker crash after a checkpoint, recovery resumes"
KEY="demo-crash-$RANDOM"
RESP=$(create_task "$KEY" '{"taskType":"research_report","payload":{"topic":"崩溃恢复","sections":["现状","方案"]},"options":{"maxAttempts":3,"demo":{"step":"collect_sources","crashAfterStep":true}}}')
ID=$(printf '%s' "$RESP" | jget taskId)
STATUS=$(wait_terminal "$ID" 60)
echo "    taskId = $ID, final status = $STATUS"
echo "    events:"
curl -s "$API/tasks/$ID/events?limit=50" | python3 -c "import sys,json;d=json.load(sys.stdin);[print('      -',e['type']) for e in reversed(d['items'])]"
hr

# 6) Cancel a running task ---------------------------------------------------
echo "[6] Cancel: submit a slow task, cancel while RUNNING -> CANCELLED"
KEY="demo-cancel-$RANDOM"
RESP=$(create_task "$KEY" '{"taskType":"research_report","payload":{"topic":"取消演示","sections":["现状"]},"options":{"demo":{"step":"save_report","delayMs":6000}}}')
ID=$(printf '%s' "$RESP" | jget taskId)
echo "    taskId = $ID, waiting for RUNNING..."
for _ in $(seq 1 20); do
  s=$(get_task "$ID" | jget status)
  [ "$s" = "RUNNING" ] && break
  sleep 0.5
done
echo "    cancel -> $(curl -s -X POST "$API/tasks/$ID/cancel" | jget status)"
STATUS=$(wait_terminal "$ID" 30)
echo "    final status = $STATUS"
hr
echo "Demo complete."