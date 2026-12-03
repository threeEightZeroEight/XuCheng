#!/usr/bin/env bash
#
# Real crash-recovery demo: start the app, submit a slow task, kill the app mid-step,
# restart it, and observe the task being recovered (LEASE_EXPIRED) and completed.
#
# Usage:
#   ./scripts/restart-recovery.sh                 # uses localhost:3306 defaults
#   DB_URL='jdbc:mysql://host:3306/xucheng?...' JAR=target/xucheng-1.0.0.jar ./scripts/restart-recovery.sh
#
# Requires: curl, python3, a running MySQL and a built jar (mvn -DskipTests package).

set -uo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="$BASE_URL/api/v1"
JAR="${JAR:-target/xucheng-1.0.0.jar}"
DB_URL="${DB_URL:-jdbc:mysql://localhost:3306/xucheng?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true}"
DB_USER="${DB_USER:-xucheng}"
DB_PASSWORD="${DB_PASSWORD:-xucheng}"
LEASE_DURATION="${LEASE_DURATION:-6s}"
HEARTBEAT_INTERVAL="${HEARTBEAT_INTERVAL:-2s}"
APP_LOG="${APP_LOG:-/tmp/xucheng-restart-demo.log}"
APP_PID=""

jget() {
  python3 -c '
import sys, json
d = json.load(sys.stdin)
for p in sys.argv[1].split("."):
    if p:
        d = d[p]
print("" if d is None else d)
' "$1"
}

start_app() {
  java -jar "$JAR" --spring.profiles.active=local \
    --xucheng.worker.lease-duration="$LEASE_DURATION" \
    --xucheng.worker.heartbeat-interval="$HEARTBEAT_INTERVAL" \
    --spring.datasource.url="$DB_URL" \
    --spring.datasource.username="$DB_USER" \
    --spring.datasource.password="$DB_PASSWORD" \
    >"$APP_LOG" 2>&1 &
  APP_PID=$!
  for _ in $(seq 1 60); do
    code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE_URL/actuator/health" 2>/dev/null)
    [ "$code" = "200" ] && return 0
    sleep 1
  done
  echo "  app failed to become healthy; last log lines:"; tail -20 "$APP_LOG"
  return 1
}

stop_app() {
  if [ -n "$APP_PID" ]; then
    kill -9 "$APP_PID" 2>/dev/null
    wait "$APP_PID" 2>/dev/null
    APP_PID=""
  fi
}

trap 'stop_app' EXIT

echo "[0] starting app (lease=$LEASE_DURATION heartbeat=$HEARTBEAT_INTERVAL)"
start_app || exit 1

KEY="restart-$RANDOM"
BODY='{"taskType":"research_report","payload":{"topic":"重启恢复演示","sections":["现状","方案"]},"options":{"maxAttempts":3,"demo":{"step":"collect_sources","delayMs":3000}}}'
RESP=$(curl -s -X POST "$API/tasks" -H 'Content-Type: application/json' -H "Idempotency-Key: $KEY" -d "$BODY")
TASK_ID=$(printf '%s' "$RESP" | jget taskId)
echo "    submitted task = $TASK_ID"

for _ in $(seq 1 40); do
  STATUS=$(curl -s "$API/tasks/$TASK_ID" | jget status)
  [ "$STATUS" = "RUNNING" ] && break
  sleep 0.5
done
echo "    status while running = $STATUS  ->  killing app (simulated crash)"
stop_app

sleep 2
echo "[1] restarting app"
start_app || exit 1

for _ in $(seq 1 90); do
  STATUS=$(curl -s "$API/tasks/$TASK_ID" | jget status)
  case "$STATUS" in
    SUCCEEDED|FAILED|CANCELLED) break ;;
  esac
  sleep 1
done

echo "    final status = $STATUS"
echo "    event timeline:"
curl -s "$API/tasks/$TASK_ID/events?limit=50" | python3 -c '
import sys, json
data = json.load(sys.stdin)
for event in reversed(data["items"]):
    print("      -", event["type"])
'
echo "Done."