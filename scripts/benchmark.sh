#!/usr/bin/env bash
#
# Simple end-to-end throughput benchmark: submit N tasks, then poll until all reach a terminal
# state, reporting elapsed time and throughput. Numbers are local demo data, not production SLA.
#
# Usage:
#   N=200 ./scripts/benchmark.sh
#   BASE_URL=http://host:port N=500 ./scripts/benchmark.sh

set -uo pipefail

BASE_URL="${BASE_URL:-http://localhost:8080}"
API="$BASE_URL/api/v1"
N="${N:-100}"

python3 - "$N" "$API" <<'PY'
import json
import sys
import time
import urllib.request

n = int(sys.argv[1])
api = sys.argv[2]
prefix = "bench-{}".format(int(time.time()))
terminal = {"SUCCEEDED", "FAILED", "CANCELLED"}
opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

start = time.time()
ids = []
for i in range(n):
    body = json.dumps({
        "taskType": "research_report",
        "payload": {"topic": "bench-{}".format(i), "sections": ["现状"]},
        "options": {"maxAttempts": 3},
    }).encode()
    request = urllib.request.Request(
        api + "/tasks", data=body, method="POST",
        headers={"Content-Type": "application/json", "Idempotency-Key": "{}-{}".format(prefix, i)})
    with opener.open(request) as response:
        ids.append(json.load(response)["taskId"])
submit_elapsed = time.time() - start

pending = set(ids)
while pending and time.time() - start < 300:
    for task_id in list(pending):
        try:
            with opener.open(api + "/tasks/" + task_id) as response:
                status = json.load(response)["status"]
        except Exception:
            continue
        if status in terminal:
            pending.discard(task_id)
    if pending:
        time.sleep(0.2)

elapsed = time.time() - start
completed = n - len(pending)
print("submitted={} submit_time={:.2f}s elapsed={:.2f}s completed={} throughput={:.1f} tasks/s"
      .format(n, submit_elapsed, elapsed, completed, completed / elapsed if elapsed else 0))
if pending:
    print("WARNING: {} tasks still pending after timeout".format(len(pending)))
PY