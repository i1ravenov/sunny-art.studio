import createClient, { type Middleware } from 'openapi-fetch';
import type { paths } from './schema';

const XSRF_COOKIE = 'XSRF-TOKEN';
const XSRF_HEADER = 'X-XSRF-TOKEN';
const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS']);

export function readCookie(name: string): string | undefined {
  const prefix = `${name}=`;
  const match = document.cookie.split('; ').find((part) => part.startsWith(prefix));
  return match ? decodeURIComponent(match.slice(prefix.length)) : undefined;
}

let pendingCsrf: Promise<void> | null = null;

/** Makes sure the XSRF-TOKEN cookie exists (the backend issues it on GET /api/v1/auth/csrf). */
export async function ensureCsrfCookie(): Promise<void> {
  if (readCookie(XSRF_COOKIE)) {
    return;
  }
  pendingCsrf ??= fetch(new URL('/api/v1/auth/csrf', window.location.origin), { credentials: 'same-origin' })
    .then(() => undefined)
    .finally(() => {
      pendingCsrf = null;
    });
  await pendingCsrf;
}

/** Sends the XSRF-TOKEN cookie value in the X-XSRF-TOKEN header on state-changing requests (SEC-01). */
export const csrfMiddleware: Middleware = {
  async onRequest({ request }) {
    if (SAFE_METHODS.has(request.method)) {
      return request;
    }
    await ensureCsrfCookie();
    const token = readCookie(XSRF_COOKIE);
    if (token) {
      request.headers.set(XSRF_HEADER, token);
    }
    return request;
  },
};

/** Typed client generated from contracts/openapi/backend-api.json. Same origin, so cookies are sent. */
export const api = createClient<paths>({
  baseUrl: window.location.origin,
  credentials: 'same-origin',
  // Look fetch up per call (not once at import), so test interceptors such as MSW can replace it.
  fetch: (request) => globalThis.fetch(request),
});
api.use(csrfMiddleware);
