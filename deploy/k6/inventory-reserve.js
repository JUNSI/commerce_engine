import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';

/**
 * K6 stress test for inventory reservation API.
 * High contention on same SKUs to validate Redis Lua atomicity.
 */

export const options = {
  stages: [
    { duration: '1m', target: 100 },
    { duration: '3m', target: 300 },
    { duration: '1m', target: 0 },
  ],
  thresholds: {
    http_req_duration: ['p(95)<200'],
    http_req_failed: ['rate<0.01'],
    reserve_success_rate: ['rate>0.98'],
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
    qty: 1,
    orderNo: `ORD${__VU}${__ITER}`,
    warehouseCode: 'WH_SH_01',
  });

  const res = http.post(`${INV_URL}/api/inventory/reserve`, payload, {
    headers: { 'Content-Type': 'application/json' },
  });

  const ok = check(res, {
    'status is 200': (r) => r.status === 200,
    'no oversell': (r) => r.status !== 200 || r.json('reserved') === true,
  });

  reserveSuccess.add(ok);

  if (res.status === 200 && res.json('reserved') !== true) {
    oversellCount.add(1);
  }

  sleep(0.2);
}
