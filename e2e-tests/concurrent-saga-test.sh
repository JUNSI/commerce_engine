#!/bin/bash

SAGA_URL="http://localhost:8102/api/v1/sagas"
CONCURRENCY=20
TOTAL=100
PASS=0
FAIL=0

TMPDIR=$(mktemp -d)
trap "rm -rf $TMPDIR" EXIT

echo "Starting concurrent saga load test: concurrency=$CONCURRENCY, total=$TOTAL"
START_TIME=$(date +%s)

for i in $(seq 1 $TOTAL); do
  (
    RESP=$(curl -s -X POST "$SAGA_URL" \
      -H "Content-Type: application/json" \
      -d "{\"type\":\"place_order\",\"payload\":{\"customerId\":\"$i\",\"amount\":\"100.00\",\"currency\":\"CNY\"}}" \
      -w "\n%{http_code}")
    HTTP_CODE=$(echo "$RESP" | tail -n1)
    BODY=$(echo "$RESP" | sed '$d')
    if [ "$HTTP_CODE" = "200" ]; then
      STATUS=$(echo "$BODY" | grep -o '"status":"[^"]*"' | cut -d'"' -f4)
      if [ "$STATUS" = "COMPLETED" ] || [ "$STATUS" = "IN_PROGRESS" ]; then
        echo "PASS" >> "$TMPDIR/result.txt"
      else
        echo "FAIL:$BODY" >> "$TMPDIR/result.txt"
      fi
    else
      echo "FAIL:HTTP_$HTTP_CODE:$BODY" >> "$TMPDIR/result.txt"
    fi
  ) &
  if (( i % CONCURRENCY == 0 )); then
    wait
  fi
done
wait

END_TIME=$(date +%s)
DURATION=$((END_TIME - START_TIME))

PASS=$(grep -c "^PASS" "$TMPDIR/result.txt" || true)
FAIL=$(grep -c "^FAIL" "$TMPDIR/result.txt" || true)

echo "========================================"
echo "Concurrent Saga Load Test Results"
echo "========================================"
echo "Total requests : $TOTAL"
echo "Passed         : $PASS"
echo "Failed         : $FAIL"
echo "Duration       : ${DURATION}s"
echo "Throughput     : $(echo "scale=2; $TOTAL / $DURATION" | bc -l 2>/dev/null || echo "N/A") req/s"
echo "========================================"

if [ "$FAIL" -gt 0 ]; then
  echo "Sample failures:"
  grep "^FAIL" "$TMPDIR/result.txt" | head -n 5
fi
