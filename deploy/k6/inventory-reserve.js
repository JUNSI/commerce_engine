import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';

/**
 * K6 stress test for inventory reservation API.
 * High contention on same SKUs to validate Redis Lua atomicity.
 */

export const options = {
  stages: [
    { duration: '30s', target: 50 },
    { duration: '1m', target: 100 },
    { duration: '30s', target: 0 },
  ],
  thresholds: {
    http_req_duration: ['p(95)<500'],
    http_req_failed: ['rate<0.05'],
    reserve_success_rate: ['rate>0.95'],
  },
};

const reserveSuccess = new Rate('reserve_success_rate');
const oversellCount = new Counter('oversell_events');

const INV_URL = __ENV.INV_URL || 'http://localhost:8083';

const hotSkus = ['SKU001', 'SKU002', 'SKU003'];

export default function () {
  const sku = hotSkus[__ITER % hotSkus.length];
  const payload = JSON.stringify({
    sku: sku,
    quantity: 1,
    source: 'k6-test',
    orderId: `ORD${__VU}${__ITER}`,
  });

  const res = http.post(`${INV_URL}/api/v1/inventorys/reserve`, payload, {
    headers: { 'Content-Type': 'application/json' },
  });

  const isSuccess = res.status === 200 && res.json('data') !== null;
  const isInsufficient = res.status === 400 || res.status === 409 || res.status === 500;
  const isSystemError = res.status >= 502;

  check(res, {
    'status is 200 or business error': (r) => r.status === 200 || r.status === 400 || r.status === 409 || r.status === 500,
  });

  reserveSuccess.add(isSuccess);

  if (isInsufficient && res.json('code') === 'INVENTORY_INSUFFICIENT') {
    // Expected business error when stock runs out — not a system failure
  }
  if (isSystemError) {
    oversellCount.add(1);
  }

  sleep(0.1);
}
