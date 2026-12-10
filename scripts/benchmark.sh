#!/bin/bash
# v2.0: baseline performance benchmark for commerce-runtime
set -e

ENDPOINT=${1:-http://localhost:8080}
DURATION=${2:-60}

echo "=== Commerce Runtime Baseline Benchmark ==="
echo "Endpoint: $ENDPOINT"
echo "Duration: ${DURATION}s"

# Warm-up
for i in {1..10}; do
  curl -s -o /dev/null -w "%{http_code}" "$ENDPOINT/actuator/health" || true
  sleep 0.5
done

# Throughput test (requires k6 or ab)
if command -v k6 &> /dev/null; then
  k6 run --duration ${DURATION}s --vus 50 scripts/k6-smoke.js
else
  echo "k6 not installed, falling back to ab"
  ab -n 10000 -c 50 "$ENDPOINT/actuator/health"
fi

echo "=== Benchmark Complete ==="
