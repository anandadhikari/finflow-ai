// Saturation load test for the transaction write path.
//
// This script is for measuring a saturation point, not for a benchmark claim: it drives a fixed arrival rate with
// no think time, and the numbers only mean something when they are actually run and recorded in docs/performance/.
//
//   RATE=100 DURATION=40s BASE_URL=http://localhost:8080 \
//     AUTH_USERNAME=ops.alice AUTH_PASSWORD=... k6 run scripts/load-testing/saturation.js
//
// The gateway's per-caller rate limit must be raised or disabled for the run, otherwise every VU shares one
// 60-request-per-minute window and the result measures the limiter, not the service.
import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const RATE = Number(__ENV.RATE || 50);
const PRE_VUS = Number(__ENV.PRE_VUS || Math.min(RATE, 200));

export const options = {
  scenarios: {
    saturated_create: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: __ENV.DURATION || '40s',
      preAllocatedVUs: PRE_VUS,
      maxVUs: Number(__ENV.MAX_VUS || 400),
    },
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  const response = http.post(`${BASE_URL}/api/v1/auth/token`, JSON.stringify({
    username: __ENV.AUTH_USERNAME,
    password: __ENV.AUTH_PASSWORD,
  }), {
    headers: { 'Content-Type': 'application/json' },
    tags: { name: 'issue_token' },
  });
  if (response.status !== 200) {
    throw new Error(`token request failed with ${response.status}`);
  }
  return { token: JSON.parse(response.body).accessToken };
}

export default function (data) {
  const body = JSON.stringify({
    customerId: 'c0c0c0c0-0000-4000-8000-000000000099',
    amount: 2500.0,
    currency: 'INR',
    paymentMethod: 'UPI',
  });

  const response = http.post(`${BASE_URL}/api/v1/transactions`, body, {
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${data.token}`,
      'Idempotency-Key': `sat-${__VU}-${__ITER}-${Date.now()}-${Math.round(Math.random() * 1e9)}`,
    },
    tags: { name: 'create_transaction' },
    // Only the status code matters here; the body is not read and need not be kept.
    responseType: 'none',
  });

  check(response, {
    'create returned 201': (r) => r.status === 201,
  });
}
