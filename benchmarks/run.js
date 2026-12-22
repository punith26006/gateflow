import http from 'k6/http';
import { Counter, Trend } from 'k6/metrics';
import exec from 'k6/execution';

const clients = Number(__ENV.VUS);
const warm = Number(__ENV.WARM_SECONDS);
const steady = Number(__ENV.STEADY_SECONDS);
const hosts = __ENV.TARGETS.split(',');
const requests = new Counter('steady_requests');
const successes = new Counter('steady_successes');
const limited = new Counter('steady_429');
const errors = new Counter('steady_errors');
const latency = new Trend('steady_latency', true);
const successLatency = new Trend('steady_success_latency', true);

export const options = {
  scenarios: {
    warmup: { executor: 'constant-vus', vus: clients, duration: `${warm}s`, gracefulStop: '0s' },
    steady: { executor: 'constant-vus', vus: clients, startTime: `${warm}s`, duration: `${steady}s`, gracefulStop: '0s' },
  },
  discardResponseBodies: true,
  summaryTrendStats: ['count', 'min', 'med', 'p(95)', 'p(99)', 'max'],
};

export default function () {
  const target = hosts[(exec.vu.idInTest + exec.vu.iterationInScenario) % hosts.length];
  const response = http.get(`http://${target}/bench?fixture=1`, { redirects: 0, timeout: '5s' });
  if (exec.scenario.name !== 'steady') return;

  requests.add(1);
  successes.add(Number(response.status === 200));
  limited.add(Number(response.status === 429));
  errors.add(Number(response.status !== 200 && response.status !== 429));
  latency.add(response.timings.duration);
  if (response.status === 200) successLatency.add(response.timings.duration);
}

export function handleSummary(data) {
  const metadata = { topology: __ENV.TOPOLOGY, vus: clients, warmupSeconds: warm, steadySeconds: steady };
  return { [`/results/${__ENV.RESULT_NAME}.json`]: JSON.stringify({ metadata, ...data }, null, 2) + '\n' };
}
