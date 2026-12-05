// 53 Challenges — 500-user staged load + soak test (Grafana k6).
//
// Follows on from the 100-user soak of 2 Dec 2026. Steps up 100 → 200 → 300 →
// 400 → 500 concurrent users, holding each step, then holds 500 for a soak.
// 80% are guests (no login), 20% are signed-in members, the same mix as the
// 100-user run.
//
// Guests only (no accounts needed):
//   k6 run -e ALLOW_PRODUCTION=1 -e MEMBERS=0 loadtest/load-500-53challenges.js
//
// With members (one account per member VU, {n} is replaced by 1..N):
//   k6 run -e ALLOW_PRODUCTION=1 \
//          -e MEMBER_EMAIL='loadtest{n}@example.com' -e MEMBER_PASSWORD='...' \
//          loadtest/load-500-53challenges.js
//
// Options (all -e):
//   BASE_URL       default https://53challenges.com
//   USERS          peak concurrent users, default 500
//   MEMBERS        share of users who sign in, 0..1, default 0.2
//   STEP_MIN       minutes to hold each step, default 4
//   HOLD_MIN       minutes to hold the peak, default 20 (soak: 50)
//   MAX_5XX        abort after this many 5xx, default 200
//
// Run off-peak, with someone watching server CPU, memory and the
// "challenges-db" Hikari pool, and the app log open (journalctl -fu
// challenges-api). Every failure is recorded with its status, k6 error code
// and endpoint so a status-0 can be told apart as timeout, reset or refusal.

import http from 'k6/http';
import { check, sleep, fail } from 'k6';
import { Counter, Trend } from 'k6/metrics';
import exec from 'k6/execution';

const BASE = (__ENV.BASE_URL || 'https://53challenges.com').replace(/\/$/, '');
const APP = __ENV.APP_ID || '6a683318ec3c2cc96e77b420';
const USERS = parseInt(__ENV.USERS || '500', 10);
const MEMBER_SHARE = Math.min(1, Math.max(0, parseFloat(__ENV.MEMBERS ?? '0.2')));
const STEP_MIN = parseFloat(__ENV.STEP_MIN || '4');
const HOLD_MIN = parseFloat(__ENV.HOLD_MIN || '20');
const MAX_5XX = parseInt(__ENV.MAX_5XX || '200', 10);
const RELOGIN_MS = 30 * 60 * 1000;

if (!__ENV.ALLOW_PRODUCTION && /53challenges\.com/.test(BASE)) {
  fail('Refusing to load-test the live site without -e ALLOW_PRODUCTION=1');
}

const members = Math.round(USERS * MEMBER_SHARE);
const guests = USERS - members;
if (members > 0 && (!__ENV.MEMBER_EMAIL || !__ENV.MEMBER_PASSWORD)) {
  fail('Members need -e MEMBER_EMAIL (with {n}) and -e MEMBER_PASSWORD, or run with -e MEMBERS=0');
}

// 100 → 200 → 300 → 400 → 500, two minutes to climb and STEP_MIN to hold each.
function stages(peak) {
  const out = [];
  for (const share of [0.2, 0.4, 0.6, 0.8]) {
    out.push({ duration: '2m', target: Math.round(peak * share) });
    out.push({ duration: `${STEP_MIN}m`, target: Math.round(peak * share) });
  }
  out.push({ duration: '2m', target: peak });
  out.push({ duration: `${HOLD_MIN}m`, target: peak });
  out.push({ duration: '1m', target: 0 });
  return out;
}

const scenarios = {};
if (guests > 0) {
  scenarios.guests = { executor: 'ramping-vus', exec: 'guest', startVUs: 0, stages: stages(guests), gracefulRampDown: '30s' };
}
if (members > 0) {
  scenarios.members = { executor: 'ramping-vus', exec: 'member', startVUs: 0, stages: stages(members), gracefulRampDown: '30s' };
}

export const options = {
  scenarios,
  thresholds: {
    server_errors: [{ threshold: `count<${MAX_5XX}`, abortOnFail: true }],
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
    http_req_duration: ['p(95)<3000'],
    'http_req_duration{name:login}': ['p(95)<3000'],
    'http_req_duration{name:page}': ['p(95)<3000'],
    'http_req_duration{kind:entity}': ['p(95)<3000'],
    'http_req_duration{kind:function}': ['p(95)<3000'],
    login_failures: ['count<5'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

const serverErrors = new Counter('server_errors');
const networkErrors = new Counter('network_errors');
const rateLimited = new Counter('rate_limited');
const loginFailures = new Counter('login_failures');
const journeyTime = new Trend('journey_duration', true);

const JSON_HEADERS = { 'Content-Type': 'application/json' };
let logged = 0;

function record(res, name) {
  if (res.status >= 500) serverErrors.add(1, { name });
  if (res.status === 0) networkErrors.add(1, { name, code: String(res.error_code) });
  if (res.status === 429) rateLimited.add(1, { name });
  if ((res.status === 0 || res.status >= 500) && logged < 20) {
    logged++;
    console.warn(`[${new Date().toISOString()}] VU ${exec.vu.idInTest} ${name}: status ${res.status}`
      + ` error_code=${res.error_code} error=${res.error || ''} body=${String(res.body || '').slice(0, 160)}`);
  }
  return res;
}

function page(path) {
  const res = record(http.get(`${BASE}${path}`, { tags: { name: 'page' } }), `GET ${path}`);
  check(res, { 'page 200': (r) => r.status === 200 });
}

function entity(name, query = '') {
  const res = record(http.get(`${BASE}/api/apps/${APP}/entities/${name}${query}`,
    { tags: { name: `entity:${name}`, kind: 'entity' } }), `GET entities/${name}`);
  check(res, { 'entity 200': (r) => r.status === 200 });
  return res;
}

function fn(name, body) {
  const res = record(http.post(`${BASE}/api/apps/${APP}/functions/${name}`, JSON.stringify(body),
    { headers: JSON_HEADERS, tags: { name: `fn:${name}:${body.action || ''}`, kind: 'function' } }),
    `POST functions/${name} ${body.action || ''}`);
  check(res, { 'function 2xx': (r) => r.status >= 200 && r.status < 300 });
  return res;
}

// What a visitor's browser asks for on the home page and a challenge list.
function browse() {
  page('/');
  entity('SiteSetting');
  entity('ChallengeCategory');
  fn('challengeApi', { action: 'categories' });
  fn('challengeApi', { action: 'challenges' });
  fn('viralChallenges', { action: 'list' });
  sleep(2 + Math.random() * 3);
  page('/challenges');
  entity('SeriesStanding', '?sort=-total_points&limit=200');
  entity('CombinedResult', '?limit=12');
}

export function guest() {
  const start = Date.now();
  browse();
  journeyTime.add(Date.now() - start, { who: 'guest' });
  sleep(5 + Math.random() * 10);
}

let signedInAt = 0;

function login() {
  const n = exec.vu.idInTest;
  const email = __ENV.MEMBER_EMAIL.replace('{n}', String(n));
  const res = record(http.post(`${BASE}/api/auth/login`,
    JSON.stringify({ email, password: __ENV.MEMBER_PASSWORD }),
    { headers: JSON_HEADERS, tags: { name: 'login' } }), 'POST auth/login');
  const ok = check(res, {
    'login 200': (r) => r.status === 200,
    'login success': (r) => { try { return r.json('success') === true; } catch { return false; } },
  });
  if (!ok) {
    loginFailures.add(1);
    return false;
  }
  signedInAt = Date.now();
  return true;
}

export function member() {
  if (!signedInAt || Date.now() - signedInAt > RELOGIN_MS) {
    if (!login()) {
      sleep(10);
      return;
    }
  }
  const start = Date.now();
  const me = record(http.get(`${BASE}/api/auth/me`, { tags: { name: 'me' } }), 'GET auth/me');
  check(me, { 'session valid': (r) => r.status === 200 });
  browse();
  // The member-only parts of the dashboard, the calls that failed in the 100-user run.
  entity('JudgeProfile', '?limit=5');
  entity('SponsorProfile', '?limit=5');
  entity('PartnerInquiry', '?limit=10');
  entity('EntryComment', '?limit=20');
  fn('myEntries', {});
  journeyTime.add(Date.now() - start, { who: 'member' });
  sleep(5 + Math.random() * 10);
}
