// Tiny helpers for driving the real pharmacy API during integration tests.
export const BASE = process.env.API_BASE ?? "http://localhost:8095";
export const TENANT = "demo-clinic";

let passed = 0;
const failures = [];

export async function call(method, path, { token, body, headers = {}, tenant = true, raw = false } = {}) {
  const res = await fetch(BASE + path, {
    method,
    headers: {
      ...(body !== undefined && !(body instanceof FormData) ? { "Content-Type": "application/json" } : {}),
      ...(tenant ? { "X-Tenant-ID": TENANT } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: body === undefined ? undefined : body instanceof FormData ? body : JSON.stringify(body),
  });
  if (raw) return res;
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { json = text; }
  return { status: res.status, body: json };
}

export function check(name, condition, detail = "") {
  if (condition) { passed += 1; console.log(`  PASS  ${name}`); }
  else { failures.push(name); console.log(`  FAIL  ${name} ${detail}`); }
}

export function expectStatus(name, res, status) {
  check(name, res.status === status, `(got ${res.status}: ${JSON.stringify(res.body)?.slice(0, 300)})`);
  return res;
}

export function summary() {
  console.log(`\n${passed} passed, ${failures.length} failed`);
  if (failures.length) { console.log("Failed:\n - " + failures.join("\n - ")); process.exitCode = 1; }
}

export const newKey = () => crypto.randomUUID();
