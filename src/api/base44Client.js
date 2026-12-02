// The site's API client.
//
// It replaces the Base44 SDK (@base44/sdk) while keeping the calls the rest
// of the app already makes — base44.entities.X.list/filter/get/…,
// base44.functions.invoke, base44.integrations.Core.* — so no call site
// changes. What it does differently, and why:
//
// - No token in the page. The session is an HttpOnly cookie the server sets
//   at sign-in (SessionCookies on the server); the browser sends it with
//   same-origin requests and page scripts cannot read it. Nothing is stored
//   in localStorage or sent as an Authorization header.
// - No tracking id. The SDK added a permanent X-Base44-Anonymous-Id (kept in
//   localStorage) to every request, consent or not, plus the full page URL in
//   X-Origin-URL — which on /reset-password included the reset token.
// - No postMessage. Inside a frame the SDK posted every request and response
//   (bodies included) to the parent window with target "*".
// - Uploads, AI and mail are this server's own (functions/integration/*).
import { appParams } from '@/lib/app-params';

const appId = () => appParams.appId || import.meta.env.VITE_BASE44_APP_ID || '';

/** An error shaped like the ones callers already read (status, data, response). */
function apiError(status, data, fallback) {
  const message = (data && (data.message || data.detail || data.error)) || fallback || `Request failed with status code ${status}`;
  const err = new Error(typeof message === 'string' ? message : fallback || 'Request failed');
  err.status = status;
  err.data = data;
  err.response = { status, data };
  return err;
}

async function request(method, url, { body, params, credentials = 'same-origin', raw = false } = {}) {
  const qs = params ? new URLSearchParams(
    Object.entries(params).filter(([, v]) => v !== undefined && v !== null && v !== '').map(([k, v]) => [k, String(v)]),
  ).toString() : '';
  const headers = { Accept: 'application/json', 'X-Requested-With': 'XMLHttpRequest' };
  let payload;
  if (body instanceof FormData) {
    payload = body;
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  }
  let res;
  try {
    res = await fetch(`/api${url}${qs ? `?${qs}` : ''}`, { method, headers, body: payload, credentials });
  } catch (e) {
    throw Object.assign(new Error('Network error. Please check your connection.'), { status: 0, cause: e });
  }
  const text = await res.text();
  let data = null;
  if (text) {
    try { data = JSON.parse(text); } catch { data = text; }
  }
  if (!res.ok) throw apiError(res.status, data);
  return raw ? { data, status: res.status, headers: res.headers } : data;
}

/** Turns an object containing File values into FormData, like the SDK did. */
function toBody(data) {
  if (data instanceof FormData) return data;
  if (data && Object.values(data).some((v) => typeof File !== 'undefined' && v instanceof File)) {
    const form = new FormData();
    Object.entries(data).forEach(([k, v]) => {
      if (typeof File !== 'undefined' && v instanceof File) form.append(k, v, v.name);
      else if (v !== null && typeof v === 'object') form.append(k, JSON.stringify(v));
      else if (v !== undefined) form.append(k, v);
    });
    return form;
  }
  return data ?? {};
}

function entity(name) {
  const base = () => `/apps/${appId()}/entities/${name}`;
  const listParams = (sort, limit, skip, fields) => ({
    sort, limit, skip, fields: Array.isArray(fields) ? fields.join(',') : fields,
  });
  return {
    list: (sort, limit, skip, fields) => request('GET', base(), { params: listParams(sort, limit, skip, fields) }),
    filter: (query, sort, limit, skip, fields) => request('GET', base(), {
      params: { q: JSON.stringify(query || {}), ...listParams(sort, limit, skip, fields) },
    }),
    get: (id) => request('GET', `${base()}/${encodeURIComponent(id)}`),
    create: (data) => request('POST', base(), { body: data }),
    update: (id, data) => request('PUT', `${base()}/${encodeURIComponent(id)}`, { body: data }),
    delete: (id) => request('DELETE', `${base()}/${encodeURIComponent(id)}`),
    deleteMany: (query) => request('DELETE', base(), { body: query }),
    bulkCreate: (rows) => request('POST', `${base()}/bulk`, { body: rows }),
    bulkUpdate: (rows) => request('PUT', `${base()}/bulk`, { body: rows }),
    updateMany: (query, data) => request('PATCH', `${base()}/update-many`, { body: { query, data } }),
    // Live updates came over Base44's socket, which this site does not use.
    // Callers poll or reload instead; this keeps their cleanup code working.
    subscribe: () => () => {},
  };
}

const entityCache = {};
const entities = new Proxy({}, {
  get(_, name) {
    if (typeof name !== 'string' || name === 'then') return undefined;
    if (!entityCache[name]) entityCache[name] = entity(name);
    return entityCache[name];
  },
});

const functions = {
  /** POSTs to a server function. Resolves to { data, status } like the SDK. */
  invoke(name, data) {
    if (typeof data === 'string') throw new Error(`Function ${name} must receive an object with named parameters`);
    return request('POST', `/apps/${appId()}/functions/${name}`, { body: toBody(data), raw: true });
  },
};

// Uploads, AI and email: this server's own replacements for Base44's "Core"
// integrations (IntegrationsController), under the functions path.
const integrations = new Proxy({}, {
  get(_, pkg) {
    if (typeof pkg !== 'string' || pkg === 'then') return undefined;
    return new Proxy({}, {
      get(__, endpoint) {
        if (typeof endpoint !== 'string' || endpoint === 'then') return undefined;
        return (data) => request('POST', `/apps/${appId()}/functions/integration/${endpoint}`, { body: toBody(data) });
      },
    });
  },
});

/** The signed-in person, or null. Role comes from the server's user table. */
async function currentSession() {
  const res = await request('GET', `/apps/${appId()}/functions/authSession`);
  return res && res.authenticated ? res.user : null;
}

const auth = {
  async me() {
    const user = await currentSession();
    if (!user) throw apiError(401, { error: 'Unauthorized' });
    return user;
  },
  async isAuthenticated() {
    try { return !!(await currentSession()); } catch { return false; }
  },
  /** Ends this session on the server (revoked, cookie cleared). */
  async logout(redirectUrl) {
    try { await request('POST', `/apps/${appId()}/functions/authLogout`); } catch { /* signed out locally regardless */ }
    if (redirectUrl) window.location.href = '/';
  },
  redirectToLogin(returnTo) {
    const target = returnTo || `${window.location.pathname}${window.location.search}`;
    window.location.href = `/login?returnTo=${encodeURIComponent(target)}`;
  },
  // Kept for old call sites: there is no token to hold in the page.
  setToken() {},
};

export const base44 = {
  entities,
  functions,
  integrations,
  auth,
  // Kept for old call sites; the session is the cookie.
  setToken() {},
};

export { request as apiRequest };
