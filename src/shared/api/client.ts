// Every module's own path already carries its full route ("/api/v1/facilities",
// "/platform/organizations" — the platform module deliberately isn't under
// /api/v1 at all, see SecurityConfig), so this is the origin the backend
// runs on, never a path prefix. Empty by default: same-origin, works behind
// any reverse proxy that fronts both apps on one host; set
// VITE_API_BASE_URL to the API's own origin (e.g. http://localhost:8081)
// only when the frontend dev server and the API aren't served from the
// same origin.
const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? "";

type DeviceLocation = { latitude: number; longitude: number; accuracy: number };
let cachedDeviceLocation: { value: DeviceLocation | null; expiresAt: number } | null = null;
let pendingDeviceLocation: Promise<DeviceLocation | null> | null = null;

function hasOrganizationAdminRole(authorization: string | null): boolean {
  if (!authorization?.startsWith("Bearer ")) return false;
  try {
    const payload = authorization.slice(7).split(".")[1];
    const roles = JSON.parse(atob(payload.replace(/-/g, "+").replace(/_/g, "/"))).roles;
    return Array.isArray(roles) && roles.includes("ORG_ADMIN");
  } catch {
    return false;
  }
}

async function geofenceHeaders(path: string, init?: RequestInit): Promise<Record<string, string>> {
  // Session restoration must not wait for a browser location-permission
  // prompt: /auth/me is not a facility-scoped clinical action, and blocking
  // it leaves every protected route stuck before it can render.
  if (path.startsWith("/api/v1/auth/")) return {};
  const headers = new Headers(init?.headers);
  const authorization = headers.get("Authorization");
  if (!authorization || !headers.has("X-Tenant-ID") || hasOrganizationAdminRole(authorization)) return {};
  if (!navigator.geolocation) return {};

  const location = await currentDeviceLocation();
  return location ? {
    "X-Geofence-Latitude": String(location.latitude),
    "X-Geofence-Longitude": String(location.longitude),
    "X-Geofence-Accuracy": String(location.accuracy),
  } : {};
}

function currentDeviceLocation(): Promise<DeviceLocation | null> {
  const now = Date.now();
  if (cachedDeviceLocation && cachedDeviceLocation.expiresAt > now) return Promise.resolve(cachedDeviceLocation.value);
  if (pendingDeviceLocation) return pendingDeviceLocation;
  const pending = new Promise<DeviceLocation | null>(resolve => {
    navigator.geolocation.getCurrentPosition(
      position => {
        const value = { latitude: position.coords.latitude, longitude: position.coords.longitude,
          accuracy: position.coords.accuracy };
        cachedDeviceLocation = { value, expiresAt: Date.now() + 15000 };
        resolve(value);
      },
      () => {
        cachedDeviceLocation = { value: null, expiresAt: Date.now() + 5000 };
        resolve(null);
      },
      { enableHighAccuracy: true, maximumAge: 10000, timeout: 7000 },
    );
  }).finally(() => { pendingDeviceLocation = null; });
  pendingDeviceLocation = pending;
  return pending;
}

// Exposed for the one caller that needs the backend's origin as a real,
// absolute URL rather than a fetch path — the Microsoft SSO "start" link
// (LoginScreen.tsx) is a plain <a href>, a full-page browser navigation
// that has to resolve on its own, unlike every apiClient.* call below
// which fetch() resolves against API_BASE_URL automatically.
export function apiOrigin(): string {
  return API_BASE_URL;
}

// Some conflicts carry a machine-readable `code` (and, for duplicates, the record
// that already exists) so a screen can offer a precise next step instead of a
// generic error banner - e.g. "Use MedSupply Wholesalers instead".
export interface ApiErrorExtras {
  code?: string;
  existing?: { id: string; name: string };
  similar?: boolean;
}

export class ApiError extends Error {
  status: number;
  fieldErrors?: Record<string, string>;
  code?: string;
  existing?: { id: string; name: string };
  similar?: boolean;

  constructor(message: string, status: number, fieldErrors?: Record<string, string>, extras?: ApiErrorExtras) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.fieldErrors = fieldErrors;
    this.code = extras?.code;
    this.existing = extras?.existing;
    this.similar = extras?.similar;
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  // FormData bodies (multipart uploads) must NOT get a manual Content-Type
  // — the browser sets one itself, including the multipart boundary, only
  // if left alone. Forcing application/json here would silently corrupt
  // every upload.
  const isFormData = init?.body instanceof FormData;
  const locationHeaders = await geofenceHeaders(path, init);
  const res = await fetch(`${API_BASE_URL}${path}`, {
    ...init,
    headers: {
      ...(isFormData ? {} : { "Content-Type": "application/json" }),
      ...init?.headers,
      ...locationHeaders,
    },
  });

  if (!res.ok) {
    const headers = new Headers(init?.headers);
    if ((res.status === 401 || res.status === 419) && headers.has("Authorization") && headers.has("X-Tenant-ID")
      && !path.startsWith("/api/v1/auth/unlock")) {
      window.dispatchEvent(new CustomEvent("ulwembu:session-ended", { detail: { status: res.status } }));
    }
    const body = await res.json().catch(() => null);
    throw new ApiError(body?.message ?? res.statusText, res.status, body?.fieldErrors, {
      code: body?.code,
      existing: body?.existing,
      similar: body?.similar,
    });
  }

  // Not just `res.status === 204` — a 200 with an empty body (the password-
  // reset endpoints' own bug, caught by real browser testing: curl never
  // parses the body, so it never noticed) hits the exact same "nothing here
  // to parse" case. res.json() on empty text throws a SyntaxError that
  // request() doesn't catch, silently turning a successful call into a
  // rejected promise. Every void endpoint SHOULD return 204 (and does,
  // elsewhere in this codebase) — this is the fallback for the one that
  // didn't, not a reason to stop bothering with 204.
  const text = await res.text();
  if (!text) return undefined as T;
  return JSON.parse(text) as T;
}

// Typed client every module's api/ folder calls through.
// Optional `init` on each method — platform.ts needs it to attach
// X-Platform-Key, tenant modules will need it for Authorization/X-Tenant-ID
// the same way once they're wired up too.
export const apiClient = {
  get: <T>(path: string, init?: RequestInit) => request<T>(path, init),
  post: <T>(path: string, body?: unknown, init?: RequestInit) =>
    request<T>(path, {
      ...init,
      method: "POST",
      body: body instanceof FormData ? body : body ? JSON.stringify(body) : undefined,
    }),
  put: <T>(path: string, body?: unknown, init?: RequestInit) =>
    request<T>(path, { ...init, method: "PUT", body: body ? JSON.stringify(body) : undefined }),
  patch: <T>(path: string, body?: unknown, init?: RequestInit) =>
    request<T>(path, { ...init, method: "PATCH", body: body ? JSON.stringify(body) : undefined }),
  delete: <T>(path: string, init?: RequestInit) => request<T>(path, { ...init, method: "DELETE" }),
};
