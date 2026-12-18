import http from 'k6/http';
import { check } from 'k6';

// Load test for the redirect hot path. Works against any LinkPulse instance.
//
// Usage:
//   BASE_URL=http://localhost:8080 SHORT_CODE=abc123 VUS=50 DURATION=20s k6 run loadtest/redirect-load.js
//
// Parameters (environment variables):
//   BASE_URL    base URL of the instance under test (default http://localhost:8080)
//   SHORT_CODE  a valid, active short code (required)
//   VUS         number of concurrent virtual users (default 50)
//   DURATION    test duration (default 20s)
//   UA          User-Agent header sent with each request (default a desktop Chrome UA)
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const SHORT_CODE = __ENV.SHORT_CODE;
const VUS = Number(__ENV.VUS || 50);
const DURATION = __ENV.DURATION || '20s';
const UA = __ENV.UA ||
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36';

if (!SHORT_CODE) {
  throw new Error('SHORT_CODE environment variable is required');
}

export const options = {
  scenarios: {
    redirects: {
      executor: 'constant-vus',
      vus: VUS,
      duration: DURATION,
    },
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    checks: ['rate>0.99'],
  },
};

export default function () {
  // redirects: 0 => do not follow the 302, measure only the LinkPulse server response.
  const res = http.get(`${BASE_URL}/${SHORT_CODE}`, {
    redirects: 0,
    headers: {
      'User-Agent': UA,
      'Referer': 'https://www.github.com/linkpulse/loadtest',
    },
    tags: { name: 'redirect' },
  });

  check(res, {
    'status is 302': (r) => r.status === 302,
    'Location header present': (r) => !!r.headers['Location'],
    'Cache-Control is no-store': (r) => r.headers['Cache-Control'] === 'no-store',
  });
}
