import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

/**
 * K6 load test for place-order saga end-to-end flow.
 * Targets: bff-web -> order-service -> saga-orchestrator -> compliance/detection/inventory/payment
 */

export const options = {
  stages: [
    { duration: '2m', target: 50 },   // Ramp up
    { duration: '5m', target: 50 },   // Steady state
    { duration: '2m', target: 100 },  // Stress
    { duration: '2m', target: 0 },    // Ramp down
  ],
  thresholds: {
    http_req_duration: ['p(95)<500', 'p(99)<1000'],
    http_req_failed: ['rate<0.01'],
    saga_success_rate: ['rate>0.99'],
  },
};

const sagaSuccess = new Rate('saga_success_rate');
const sagaLatency = new Trend('saga_latency');
const inventoryFail = new Counter('inventory_failures');

const BASE_URL = __ENV.BFF_URL || 'http://localhost:8100';

export default function () {
  const payload = JSON.stringify({
    customerId: `cust_${__VU}_${__ITER}`,
    channel: 'Web',
    items: [
      { sku: 'SKU001', qty: 1, price: 88000 },
      { sku: 'SKU002', qty: 1, price: 125000 },
    ],
    shippingAddress: {
      recipientName: 'Test User',
      phone: '13800138000',
      province: 'Shanghai',
      city: 'Shanghai',
      district: 'Pudong',
      detail: 'Lujiazui 1号',
    },
    paymentMethod: 'wechat',
  });

  const start = Date.now();
  const res = http.post(`${BASE_URL}/api/web/orders`, payload, {
    headers: { 'Content-Type': 'application/json', 'Idempotency-Key': `${__VU}-${__ITER}` },
  });
  const latency = Date.now() - start;
  sagaLatency.add(latency);

  const success = check(res, {
    'status is 200 or 201': (r) => r.status === 200 || r.status === 201,
    'response has orderNo': (r) => r.json('orderNo') !== undefined,
  });

  sagaSuccess.add(success);

  if (res.status === 409) {
    inventoryFail.add(1);
  }

  sleep(Math.random() * 2 + 1);
}
