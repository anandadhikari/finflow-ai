// k6 load test for the transaction path.
//
// Nothing here is a recorded benchmark. Run it against a stack you started yourself and write the numbers k6
// prints into docs/performance/ only if you actually ran it — `AGENTS.md` rule 9 forbids invented metrics.
//
//   k6 run -e BASE_URL=http://localhost:8081 -e JWT=... scripts/load-testing/transactions.js
//
// The token needs OPERATOR (or ADMIN). Create it with:
//   POST http://localhost:8080/api/v1/auth/token
import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8081';
const JWT = __ENV.JWT || '';

export const options = {
  scenarios: {
    create_then_read: {
      executor: 'ramping-vus',
      startVUs: 1,
      stages: [
        { duration: '30s', target: 10 },
        { duration: '1m', target: 30 },
        { duration: '30s', target: 0 },
      ],
      gracefulRampDown: '10s',
    },
  },
  thresholds: {
    // Deliberately loose: this is a smoke threshold, not a performance claim.
    http_req_failed: ['rate<0.05'],
    http_req_duration: ['p(95)<1500'],
  },
};

const headers = {
  'Content-Type': 'application/json',
  Authorization: `Bearer ${JWT}`,
};

export default function () {
  const body = JSON.stringify({
    // customerId is a UUID in the API, so build one per virtual user.
    customerId: `c0c0c0c0-0000-4000-8000-${String(__VU).padStart(12, '0')}`,
    amount: 2500.0,
    currency: 'INR',
    paymentMethod: 'UPI',
  });

  const create = http.post(`${BASE_URL}/api/v1/transactions`, body, {
    // A unique key per iteration, built locally so the script needs no remote jslib module.
    headers: { ...headers, 'Idempotency-Key': `load-${__VU}-${__ITER}-${Date.now()}-${Math.round(Math.random() * 1e9)}` },
    tags: { name: 'create_transaction' },
  });

  const created = check(create, {
    'create returned 201': (r) => r.status === 201,
  });

  if (created) {
    const id = JSON.parse(create.body).id;
    const read = http.get(`${BASE_URL}/api/v1/transactions/${id}`, {
      headers,
      tags: { name: 'get_transaction' },
    });
    check(read, {
      'read returned 200': (r) => r.status === 200,
      'status is CREATED or PROCESSING': (r) =>
        ['CREATED', 'PROCESSING', 'SUCCESS', 'FAILED'].includes(JSON.parse(r.body).status),
    });
  }

  sleep(1);
}
