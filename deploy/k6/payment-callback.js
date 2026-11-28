import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate } from 'k6/metrics';

/**
 * K6 load test for adapter webhook callback endpoints.
 * Simulates WeChat/Alipay/UnionPay concurrent callbacks.
 */

export const options = {
  stages: [
    { duration: '1m', target: 200 },
    { duration: '3m', target: 200 },
    { duration: '1m', target: 0 },
  ],
  thresholds: {
    http_req_duration: ['p(95)<100'],
    http_req_failed: ['rate<0.005'],
    callback_ack_rate: ['rate>0.999'],
  },
};

const callbackAck = new Rate('callback_ack_rate');

const ADAPTER_URL = __ENV.ADAPTER_URL || 'http://localhost:8200';

const vendors = ['wechat', 'alipay', 'unionpay'];

export default function () {
  const vendor = vendors[__ITER % vendors.length];
  const body = JSON.stringify({
    out_trade_no: `ORD${__VU}${__ITER}`,
    transaction_id: `TXN${__VU}${__ITER}`,
    status: 'SUCCESS',
    time_end: new Date().toISOString(),
  });

  const res = http.post(`${ADAPTER_URL}/callbacks/${vendor}/notify`, body, {
    headers: {
      'Content-Type': 'application/json',
      'X-Signature': 'mock-signature',
    },
  });

  const ok = check(res, {
    'status is 200': (r) => r.status === 200,
    'response contains success code': (r) => r.body.includes('SUCCESS') || r.body.includes('code'),
  });

  callbackAck.add(ok);
  sleep(0.5);
}
