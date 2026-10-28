/**
 * Calls to the Java backend on the local server (plain HTTPS requests).
 */
const API_URL = import.meta.env.VITE_API_URL || '';

let getToken = () => null;

/** Plug in your existing login, e.g. setTokenProvider(() => auth.accessToken). */
export function setTokenProvider(fn) {
  getToken = fn;
}

export class ApiError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

async function request(path, { method = 'GET', body } = {}) {
  const headers = { 'Content-Type': 'application/json' };
  const token = getToken();
  if (token) headers.Authorization = `Bearer ${token}`;

  let res;
  try {
    res = await fetch(`${API_URL}${path}`, {
      method,
      headers,
      body: body ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new ApiError(0, 'SERVER_UNREACHABLE', 'Cannot reach the server.');
  }

  if (res.status === 204) return null;
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new ApiError(res.status, data.code || 'ERROR', data.message || `Server error (${res.status})`);
  }
  return data;
}

/** Save a new fingerprint. capture = the object returned by startScan(). */
export function enrollFingerprint({ userId, finger, capture }) {
  return request('/api/v1/fingerprints/enroll', {
    method: 'POST',
    body: {
      userId,
      finger,
      image: capture.image,
      dpi: capture.dpi,
      quality: capture.quality,
      stationId: capture.stationId,
    },
  }); // -> { fingerprintId, userId, finger }
}

/** Is this person really userId? (1:1) */
export function verifyFingerprint({ userId, capture }) {
  return request('/api/v1/fingerprints/verify', {
    method: 'POST',
    body: { userId, image: capture.image, dpi: capture.dpi, stationId: capture.stationId },
  }); // -> { match, score, matchedFinger }
}

/** Who is this? (1:N) */
export function identifyFingerprint({ capture }) {
  return request('/api/v1/fingerprints/identify', {
    method: 'POST',
    body: { image: capture.image, dpi: capture.dpi, stationId: capture.stationId },
  }); // -> { match, userId, finger, score }
}

export function listFingerprints(userId) {
  return request(`/api/v1/users/${encodeURIComponent(userId)}/fingerprints`);
}

export function deleteFingerprint(id) {
  return request(`/api/v1/fingerprints/${id}`, { method: 'DELETE' });
}
