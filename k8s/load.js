import http from 'k6/http';
import { Counter } from 'k6/metrics';

const catalog = new Counter('catalog_success');
const denied = new Counter('catalog_throttled');
const errors = new Counter('catalog_unexpected');
const origin = __ENV.GATEFLOW_URL;

http.setResponseCallback(http.expectedStatuses(200, 429));

const vus = Number(__ENV.GATEFLOW_VUS || 40);
const duration = `${Number(__ENV.GATEFLOW_SECONDS || 120)}s`;
const rate = Number(__ENV.GATEFLOW_RPS || 0);

export const options = {
  scenarios: {
    catalog: rate > 0
      ? { executor: 'constant-arrival-rate', rate, timeUnit: '1s', duration, preAllocatedVUs: vus, maxVUs: vus, gracefulStop: '5s' }
      : { executor: 'constant-vus', vus, duration, gracefulStop: '5s' },
  },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    http_req_failed: ['rate==0'],
    ...(rate > 0 ? { dropped_iterations: ['count==0'] } : {}),
  },
};

export default function () {
  const response = http.get(`${origin}/api/catalog`, { timeout: '4s' });
  catalog.add(response.status === 200 ? 1 : 0);
  denied.add(response.status === 429 ? 1 : 0);
  errors.add(response.status !== 200 && response.status !== 429 ? 1 : 0);
}

export function handleSummary(data) {
  return { stdout: `${JSON.stringify(data)}\n` };
}
