import type { AuthenticatedUser } from "./types";
import { apiClient } from "./client";


const TENANT_TOKEN_KEY = "ulwembu.tenantToken";
const TENANT_SLUG_KEY = "ulwembu.tenantSlug";

// sessionStorage, not localStorage — same reasoning as the platform token
// store (shared/api/platform.ts): clears when the tab closes rather than
// sitting around indefinitely.
export function getTenantToken(): string | null {
  return sessionStorage.getItem(TENANT_TOKEN_KEY);
}

function setTenantToken(token: string): void {
  sessionStorage.setItem(TENANT_TOKEN_KEY, token);
}

// Another open tab's session, handed over so this tab opens signed in
// (tabSession.ts).
export function adoptTenantSession(token: string, slug: string | null): void {
  setTenantToken(token);
  if (slug) setTenantSlug(slug);
}

// A successful server-side continuation replaces the signed token in this tab.
export function replaceTenantToken(token: string): void {
  setTenantToken(token);
}

export function getTenantSlug(): string | null {
  return sessionStorage.getItem(TENANT_SLUG_KEY);
}

function setTenantSlug(slug: string): void {
  sessionStorage.setItem(TENANT_SLUG_KEY, slug);
}

// Clears the token only, deliberately leaves the slug — it isn't sensitive
// (it's already sitting in the URL of every tenant page), and RequireAuth's
// own redirect reads getTenantSlug() to send a signed-out visitor back to
// their own org's login rather than the bare /login gate. Erasing it here
// used to race that exact redirect: BrowserRouter's location update can lag
// one render behind a plain setState-driven one, so RequireAuth was
// observed re-rendering with the new path already in window.location but
// the old route tree (and therefore this component) still mounted — if the
// slug was already gone by then, its own redirect fell back to bare /login
// and silently overwrote whichever tenant-scoped URL the sign-out click had
// just navigated to. The next login() call overwrites this regardless of
// which org signs in next, so nothing goes stale.
export function clearTenantAuth(): void {
  sessionStorage.removeItem(TENANT_TOKEN_KEY);
}

// Every other tenant-scoped module (staff.ts, organization.ts) sends these
// on every call — Authorization from login, X-Tenant-ID from whichever
// slug was used to log in. There's no tenant-resolution mechanism (no
// subdomain routing, no real GET .../branding endpoint yet — see
// TenantContext.tsx's own why-note) beyond "whatever was typed into the
// login form," which is why login() takes it as a real form field below,
// not something inferred.
export function tenantAuthHeaders(): HeadersInit {
  const token = getTenantToken();
  const slug = getTenantSlug();
  return {
    ...(token ? { Authorization: `Bearer ${token}` } : {}),
    ...(slug ? { "X-Tenant-ID": slug } : {}),
  };
}

// JWTs are signature-protected, not confidentiality-protected — decoding
// the payload client-side (no verification, the server already did that)
// to read the roles claim is the normal, correct way apps read their own
// token's claims for UI-only role gating. The real enforcement is still
// entirely server-side (SecurityConfig's hasRole checks); this only
// decides what the UI shows, same trust boundary as any other client-side
// state.
function decodeRolesFromToken(token: string): string[] {
  try {
    const payload = token.split(".")[1];
    const decoded = JSON.parse(atob(payload.replace(/-/g, "+").replace(/_/g, "/")));
    return Array.isArray(decoded.roles) ? decoded.roles : [];
  } catch {
    return [];
  }
}

export interface LoginPayload {
  email: string;
  password: string;
  tenantSlug: string;
}

export interface LoginResponse {
  accessToken: string | null;
  expiresAt: string | null;
  user: UserSummary | null;
  mfaRequired?: boolean;
  mfaEnrolmentRequired?: boolean;
  challengeToken?: string | null;
  challengeExpiresAt?: string | null;
  recoveryCodes?: string[] | null;
  recoveryCodesRemaining?: number | null;
}

interface UserSummary {
  id: string;
  email: string;
  firstName: string;
  lastName: string;
  sapcNumber?: string | null;
}

export type LoginOutcome =
  | { type: "authenticated"; user: AuthenticatedUser }
  | { type: "mfa"; challengeToken: string; challengeExpiresAt: string; enrolmentRequired: boolean };

// Shared by login() and getCurrentUser() below — the real LoginResponse/
// UserSummary has no role field at all (the known drift api-reference.html
// already flags, "Tenant auth" section); both read it from the token's own
// roles claim instead of leaving it hardcoded.
function buildAuthenticatedUser(summary: UserSummary, token: string): AuthenticatedUser {
  const roles = decodeRolesFromToken(token);
  return {
    id: summary.id,
    email: summary.email,
    firstName: summary.firstName,
    lastName: summary.lastName,
    role: roles.includes("ORG_ADMIN") ? "ORG_ADMIN" : (roles[0] ?? "STAFF"),
    sapcNumber: summary.sapcNumber ?? null,
  };
}

export async function login(payload: LoginPayload): Promise<LoginOutcome> {
  clearTenantAuth();
  setTenantSlug(payload.tenantSlug);
  const response = await apiClient.post<LoginResponse>(
    "/api/v1/auth/login",
    { email: payload.email, password: payload.password },
    { headers: { "X-Tenant-ID": payload.tenantSlug } },
  );
  if (response.mfaRequired) {
    if (!response.challengeToken || !response.challengeExpiresAt) {
      throw new Error("The server returned an incomplete MFA challenge.");
    }
    return {
      type: "mfa",
      challengeToken: response.challengeToken,
      challengeExpiresAt: response.challengeExpiresAt,
      enrolmentRequired: !!response.mfaEnrolmentRequired,
    };
  }
  if (!response.accessToken || !response.user) {
    throw new Error("The server returned an incomplete sign-in response.");
  }
  setTenantToken(response.accessToken);
  return { type: "authenticated", user: buildAuthenticatedUser(response.user, response.accessToken) };
}

export function establishMfaSession(response: LoginResponse): AuthenticatedUser {
  if (!response.accessToken || !response.user) {
    throw new Error("The server returned an incomplete MFA sign-in response.");
  }
  setTenantToken(response.accessToken);
  return buildAuthenticatedUser(response.user, response.accessToken);
}

// SsoCallbackPage's own counterpart to login() above — by the time that
// page runs, MicrosoftSsoService has already authenticated the person and
// issued a real token, handed over as a query param on the redirect back
// from the backend rather than as a JSON response body (there was no fetch
// call for a response to belong to; this followed a full-page Microsoft
// sign-in redirect). Stores it exactly the same way login() does, then
// round-trips through getCurrentUser() to get the name/email login()'s own
// response carries directly.
export async function establishSsoSession(tenantSlug: string, accessToken: string): Promise<AuthenticatedUser> {
  setTenantSlug(tenantSlug);
  setTenantToken(accessToken);
  return getCurrentUser();
}

// AuthProvider's own rehydration on a fresh page load (AuthContext.tsx's
// own why-note) — a stored tenant token proves someone was signed in, but
// carries no name/email of its own (JwtService only embeds sub/tenant/
// roles/tokenVersion), so this round-trips to the server for the same
// identity login() already returned. Throws (ApiError, typically 401) if
// the token's expired or invalid — the caller's job to catch that and
// clear it, not this function's.
export async function getCurrentUser(): Promise<AuthenticatedUser> {
  const token = getTenantToken();
  if (!token) throw new Error("No stored session to rehydrate");
  const summary = await apiClient.get<UserSummary>("/api/v1/auth/me", { headers: tenantAuthHeaders() });
  return buildAuthenticatedUser(summary, token);
}

// Real from here on — PasswordResetService (api-reference.html, "Tenant
// auth" section). Both endpoints are permitAll server-side (no token exists
// yet for someone who can't log in), but TenantFilter still resolves the
// schema to search from X-Tenant-ID alone, independent of the Authorization
// header — built from the tenantSlug passed in here, same as login()'s own
// payload field, rather than tenantAuthHeaders()'s sessionStorage-backed
// getTenantSlug(): someone who has never successfully logged in on this
// device has no slug in storage yet, only the one in the URL they arrived
// on (ForgotPasswordScreen's own :tenantSlug route param).
export interface RequestPasswordResetPayload {
  email: string;
  tenantSlug: string;
}

export async function requestPasswordReset(payload: RequestPasswordResetPayload): Promise<void> {
  await apiClient.post<void>(
    "/api/v1/auth/password-reset/request",
    { email: payload.email },
    { headers: { "X-Tenant-ID": payload.tenantSlug } },
  );
}

export interface ResetPasswordPayload {
  email: string;
  code: string;
  newPassword: string;
  tenantSlug: string;
}

export async function resetPassword(payload: ResetPasswordPayload): Promise<void> {
  await apiClient.post<void>(
    "/api/v1/auth/password-reset/confirm",
    { email: payload.email, code: payload.code, newPassword: payload.newPassword },
    { headers: { "X-Tenant-ID": payload.tenantSlug } },
  );
}
