# Platform Management — Backend Development Brief

Scope: everything under **SADM** (Super Admin & Tenant Management) — the same 19-story area covered in `docs/user-stories/sprint-1-mvp0-user-stories.html`, but written for whoever picks up the engineering tickets. Backend only — no frontend/UI concerns below; see the user-stories doc for the design side of this same scope.

Assumes the reader knows Java/Spring but nothing about this codebase's history — every "already built" claim below was verified directly against the current source, not assumed.

---

## Part 1 — Already Built & Tested (ship-ready)

| Capability | Endpoint | Service | Verified |
|---|---|---|---|
| Platform operator login | `POST /platform/auth/login` | `PlatformAuthService.login()` | Real lockout tested: 5 fails locks, 30-min auto-clear, correct password after still 423 until cleared |
| Provision a new org + first admin(s) | `POST /platform/organizations` | `OrganizationProvisioningService.provisionOrganization()` | Multi-admin, duplicate-slug 409, tenant schema migration all confirmed live |
| List orgs — search, filter, sort | `GET /platform/organizations?q=&status=&sort=` | `.listOrganizations(query, status, oldestFirst)` via `Specification` | All 3 params combinable, confirmed by curl against real data |
| Org detail | `GET /platform/organizations/{id}` | `.getOrganization()` | Returns `id, slug, displayName, status, createdAt`; 404 via `OrganizationNotFoundException` |
| Add admin(s) to an existing org | `POST /platform/organizations/{id}/admins` | `.addAdmins()` | 409 if org suspended (`OrganizationSuspendedException`) |
| List an org's admins | `GET /platform/organizations/{id}/admins` | `.listAdmins()` → `StaffService.listOrgAdmins()` | Returns ORG_ADMIN holders only — not every user, see Part 3.4 |
| Remove an admin | `DELETE /platform/organizations/{id}/admins/{userId}` | `.removeAdmin()` | `LastRemainingAdminException` → 409 blocks removing the last one; `NotAnOrgAdminException` → 400 on a no-op removal |
| Suspend / reactivate an org | `POST /platform/organizations/{id}/suspend` \| `/reactivate` | `.suspend()` / `.reactivate()` | Suspension correctly 404s every request against that tenant until reactivated |
| Org branding (logo) read/write | `GET /api/v1/organization`, `POST /api/v1/admin/organization/logo` | `OrganizationBrandingService` | Real S3 upload, tested end to end |

**Data model already in place:** `control.organizations`, `control.platform_operators`, `control.platform_audit_log` (all in `db/migration/control/`). `Organization` entity has `id, slug, schemaName, displayName, status, createdAt, branding`. `PlatformOperator` entity already has full lockout/unlock domain logic implemented — `lock()`, `unlock()`, `incrementFailedAttempts()`, `setPasswordHash()` (which correctly bumps `tokenVersion` to invalidate old sessions) all exist and are exercised via `PlatformAuthService.login()`. This matters for Part 3.3 — the hard domain logic for operator management is done; what's missing is the service/controller layer exposing it.

---

## Part 2 — Built, But Needs Testing or Enhancement

- **`OrganizationRepository`/`PlatformOperatorRepository` pagination** — `GET /platform/organizations` and `.../admins` have no page size limit. Fine at current data volume; will need real pagination before either list grows past a few hundred rows.
- **Provisioning is not atomic across multiple admins** — if admin 3 of 5 fails a uniqueness check, 1–2 already exist and 4–5 are never attempted, and the response doesn't distinguish "fully succeeded" from "partially succeeded." Known, documented, not yet fixed.
- **`PlatformOperatorBootstrap` only runs under the `dev` Spring profile** — there is no production-safe path to create the very first platform operator. Today's only operator was inserted directly into the database. Needs a real decision (one-off deploy script vs. a guarded prod-safe bootstrap endpoint) before this goes anywhere beyond a dev machine.
- **Docker Compose full-stack path (`docker compose up -d` building the `api` image) has never been run end-to-end** — no Docker daemon was available when it was built. The native `mvn spring-boot:run` path is fully tested. Worth a real run-through before relying on it.
- **No dedicated "check slug availability" endpoint exists** — uniqueness is only ever enforced via a 409 on `POST /platform/organizations` itself, not a separate pre-check.

---

## Part 3 — To Be Developed

> **Coordination note — read this before starting, if these tickets are running in parallel.**
> - **`GlobalExceptionHandler.java`** is edited by *three* separate tickets across this brief set: 3.2 (`FoundationModuleException`), 3.3 (`LastActiveOperatorException`), and `audit-data-change-backend.html`'s 4.2 (`MissingReasonCodeException`). Keep each addition as its own small, early commit — don't bundle it into a larger PR — so three people adding one method each doesn't turn into a real merge conflict.
> - **`OrganizationProvisioningService.java`** is edited by 3.2 (new `setModuleEnabled()` method), 3.3 (promoting `generateTemporaryPassword()` to a shared utility), and later by `audit-data-change-backend.html`'s ticket 5 (upgrading the `ORGANIZATION_PROVISIONED` audit call). Same advice: small, separate commits.
> - **Migration version numbers written anywhere in this doc are illustrative, not reserved.** `db/migration/control/` currently ends at `V2`, and *three* tickets each land a new migration there — 3.1 (`sector_type`), 3.2 (`module_entitlements`, shown here as `V3`), and 3.3 (the `target_operator_id` column). If picked up independently, more than one developer will reach for `V3`. Whoever starts a ticket checks the real next number in `db/migration/{control,tenant}/` that day and claims it then, not whatever's printed in this document.
> - If 3.2 (module entitlement) is picked up before `audit-data-change-backend.html`'s `AuditSnapshot` utility exists, its `MODULE_ENABLED`/`MODULE_DISABLED` audit calls will land with `null, null` before/after values — repeating the exact gap that other doc exists to fix. Not a conflict, but real rework if the order flips. See that doc's suggested ticket order.

### 3.1 Organization sector type

**Story:** As the platform, I need `Organization` to carry a `sector_type` (Public / Private / Occupational) so tenant defaults can vary by sector.

- Migration: `ALTER TABLE control.organizations ADD COLUMN sector_type VARCHAR(20) NOT NULL DEFAULT 'PRIVATE' CHECK (sector_type IN ('PUBLIC','PRIVATE','OCCUPATIONAL'))` (new file under `db/migration/control/`).
- Add `SectorType` enum (mirror how `OrganizationStatus`/`Gender` are done elsewhere).
- Add field + getter to `Organization` entity, `sectorType` to `ProvisionOrganizationRequest` and `OrganizationSummary`.
- No default-module-set logic yet — that depends on 3.2 existing first. Land the field alone; wire the defaulting behavior once module entitlement exists.

**Effort:** small. Mostly plumbing through an already-established pattern (`OrganizationStatus` is the template).

### 3.2 Module entitlement

**Story:** As the platform, I need the ability to enable/disable any module per tenant, with Platform Foundation modules (SADM/AUDT/IAM) permanently locked on and unenforceable to disable.

This is the largest net-new piece in this brief — a whole subsystem, not a CRUD endpoint:

Build it in this order — **data model → write path → read/enforcement path**. Each step is independently testable before moving to the next.

**Step 1 — the module code.** The four modules that exist so far map onto the epics already in the codebase: `SADM`, `AUDT`, `IAM` are Platform Foundation (always on); `PREG` is the first real toggleable one.

```java
// core/tenant/ModuleCode.java
public enum ModuleCode {
    SADM(true), AUDT(true), IAM(true), PREG(false);
    private final boolean foundation;
    ModuleCode(boolean foundation) { this.foundation = foundation; }
    public boolean isFoundation() { return foundation; }
}
```

**Step 2 — migration**, same style as `V1__organizations.sql`. `clinic_id` is nullable and forward-compatible with the FRS's clinic-level override rule — **there is no `Clinic` entity in this codebase yet**, so this column stays `NULL` in practice until one exists. Don't build clinic-level override logic now.

```sql
-- db/migration/control/V3__module_entitlements.sql
CREATE TABLE control.module_entitlements (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES control.organizations(id),
    clinic_id UUID, -- always NULL today, no Clinic entity exists yet
    module_code VARCHAR(20) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT true,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, clinic_id, module_code)
);
CREATE INDEX module_entitlements_tenant ON control.module_entitlements(tenant_id);
```

**Step 3 — entity + repository.** `ModuleEntitlement` (id, tenantId, clinicId, moduleCode, enabled, updatedAt) — standard JPA entity, constructor takes `(tenantId, moduleCode, enabled)`, `setEnabled()` also bumps `updatedAt`. `ModuleEntitlementRepository extends JpaRepository<ModuleEntitlement, UUID>` with `findByTenantIdAndModuleCodeAndClinicIdIsNull(UUID, ModuleCode)` and `findByTenantId(UUID)`.

**Step 4 — the exception.** Copy `LastRemainingAdminException` exactly — same shape, same 409 "conflicts with current state" reasoning, different trigger:

```java
// platform/FoundationModuleException.java
public class FoundationModuleException extends RuntimeException {
    public FoundationModuleException(String message) { super(message); }
}
```

Register in `GlobalExceptionHandler` next to the `LastRemainingAdminException` handler, same `@ExceptionHandler` → `HttpStatus.CONFLICT` shape.

> **Design decision: two endpoints, not one "toggle."** The obvious reading of this story is `POST .../modules/{moduleCode}/toggle`, but this codebase already has a precedent for exactly this shape — `Organization`'s status isn't one `POST .../toggle-status` either, it's two explicit endpoints: `POST .../suspend` and `POST .../reactivate`. Follow that: `POST .../modules/{moduleCode}/enable` and `.../disable`, not a single ambiguous toggle. Idempotent, no need for the caller to know current state first, matches what's already in this file.

**Step 5 — service method** (`OrganizationProvisioningService`, new method `setModuleEnabled(organizationId, moduleCode, enabled, actingOperatorId)`): if `moduleCode.isFoundation()` throw `FoundationModuleException`; else find-or-create the `ModuleEntitlement` row, `setEnabled()`, save, `recordPlatformAudit(actingOperatorId, enabled ? "MODULE_ENABLED" : "MODULE_DISABLED", organizationId)`.

**Step 6 — controller endpoints** (`PlatformController`, new methods): `enableModule`/`disableModule`, same `@AuthenticationPrincipal PlatformOperatorPrincipal` pattern as every other mutating endpoint in that file. `@PathVariable ModuleCode moduleCode` — Spring resolves it from the enum's `name()` automatically; an invalid module code 400s before your method body runs.

> **Stop here and ship steps 1–6 as their own testable ticket.** At this point Super Admin can genuinely enable/disable PREG for a tenant and see the row change in `control.module_entitlements` — confirm with a real curl call before starting enforcement. Enforcement is a separate concern with a separate risk profile.

**Step 7 — enforcement filter (the hard part).** This is what makes disabling a module actually *mean* something. Model it on `TenantFilter` — read that file's why-notes in full first, it documents a real, previously-shipped bug in exactly this class of filter.

```java
public class ModuleEntitlementFilter extends OncePerRequestFilter {
    private static final Map<String, ModuleCode> ROUTE_MODULE_MAP = Map.of(
        "/api/v1/patients", ModuleCode.PREG  // extend as each module's real routes are built
    );
    private final ModuleEntitlementCache entitlementCache; // Step 8

    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) {
        ModuleCode moduleCode = resolveModule(req.getRequestURI());
        if (moduleCode == null || moduleCode.isFoundation()) { chain.doFilter(req, res); return; }
        String schemaName = TenantContext.getCurrentTenant(); // set by TenantFilter, runs first
        if (!entitlementCache.isEnabled(schemaName, moduleCode)) {
            FilterResponses.writeJsonError(res, HttpServletResponse.SC_FORBIDDEN, moduleCode + " is not enabled for this organization");
            return;
        }
        chain.doFilter(req, res);
    }
}
```

> **Where this filter goes matters, and it's not `TenantFilter`'s slot.** `TenantFilter` runs at `Ordered.HIGHEST_PRECEDENCE`, *ahead of* Spring Security's whole chain — correct for resolving `X-Tenant-ID`, wrong here: entitlement needs to run *after* authentication, so a bad token still 401s instead of leaking a "module disabled" 403 to an unauthenticated caller. Register it inside the security chain, same as `idleLockFilter` already is in `SecurityConfig`: `.addFilterAfter(moduleEntitlementFilter, JwtAuthenticationFilter.class)`, right next to the existing `.addFilterAfter(idleLockFilter, JwtAuthenticationFilter.class)` line. That exact ordering mistake (a filter ahead of `CorsFilter`, breaking every cross-origin preflight) was found and fixed once already in `TenantFilter` itself — don't reintroduce it here. Confirm with a real preflight `OPTIONS` request before calling this done.

**Step 8 — the cache** (satisfies FRS `NFR-PERF-030`, ≤ 60s propagation — a backend guarantee, not a UI one). Don't reach for Redis at this scale (dozens of tenants, a handful of modules) — an in-process scheduled refresh is enough:

```java
@Component
public class ModuleEntitlementCache {
    private final ModuleEntitlementRepository repository;
    private volatile Map<String, Set<ModuleCode>> enabledByTenant = Map.of();

    @Scheduled(fixedRate = 30_000) // half the NFR's budget, as margin
    public void refresh() {
        enabledByTenant = repository.findAll().stream()
            .filter(ModuleEntitlement::isEnabled)
            .collect(Collectors.groupingBy(e -> e.getTenantId().toString(),
                     Collectors.mapping(ModuleEntitlement::getModuleCode, Collectors.toSet())));
    }
    public boolean isEnabled(String schemaName, ModuleCode moduleCode) {
        return enabledByTenant.getOrDefault(schemaName, Set.of()).contains(moduleCode);
    }
}
```

Needs `@EnableScheduling` on the application class. On every toggle (Step 5), call `entitlementCache.refresh()` directly after the save, in addition to the scheduled refresh — an admin who just disabled a module shouldn't wait up to 30s to see their own change take effect.

**Testing checklist:**
- Enable/disable PREG for a real tenant → confirm the DB row and audit event.
- Disable SADM/AUDT/IAM → 409, no DB row changes.
- PREG disabled → a PREG-gated route returns 403.
- Enable PREG → the *same* route succeeds immediately (not after 30s), proving the direct-refresh-on-write path works.
- Real `OPTIONS` preflight against a PREG-gated route with PREG disabled → still gets a proper CORS response, not swallowed by the filter. This is `TenantFilter`'s exact old bug class — prove it wasn't reintroduced.
- Unauthenticated request to a PREG-gated route → 401, not 403 — proves the filter is ordered after authentication.

**Effort:** large. Ship as separate tickets: (a) steps 1–6, write path; (b) step 7, enforcement filter; (c) step 8, cache. Each is independently testable and reviewable.

### 3.3 Platform operator management

**Story:** As the platform, I need the ability to create, list, disable, reactivate, unlock, and reset the password of platform operators.

New: `PlatformOperatorController` (`/platform/operators`), `PlatformOperatorService`. Follow `PlatformController`/`OrganizationProvisioningService` as the template — same `@AuthenticationPrincipal PlatformOperatorPrincipal` pattern on every mutating endpoint, same platform-audit-log-on-every-write discipline.

| Endpoint | Notes |
|---|---|
| `POST /platform/operators` | `firstName, lastName, email` → generates temp password, calls `passwordEncoder.encode()`, saves. Duplicate email → reuse `DuplicateFieldException` (already exists, already maps to 409). |
| `GET /platform/operators?q=&status=&sort=` | Add `JpaSpecificationExecutor<PlatformOperator>` to `PlatformOperatorRepository` — same exact change already done to `OrganizationRepository`; copy that diff as the template. |
| `POST /platform/operators/{id}/disable` | Calls `operator.setStatus(DISABLED)`. New guard needed: reject if this is the last `ACTIVE` operator — add `PlatformOperatorRepository.countByStatus(ACTIVE)`, throw a new `LastActiveOperatorException` → 409 (same pattern as `LastRemainingAdminException`, register it in `GlobalExceptionHandler` the same way). Also bump `tokenVersion` on disable so existing sessions die immediately, not just on next login — `setPasswordHash()` already does this as a side effect; disable needs its own explicit bump since it doesn't change the password. |
| `POST /platform/operators/{id}/reactivate` | `operator.setStatus(ACTIVE)`. |
| `POST /platform/operators/{id}/unlock` | The domain method already exists — `operator.unlock()` is fully implemented and already used internally by `PlatformAuthService`'s auto-unlock-on-expiry path. This endpoint is almost pure wiring: load, call `unlock()`, save, audit. |
| `POST /platform/operators/{id}/reset-password` | Generate temp password (reuse `OrganizationProvisioningService.generateTemporaryPassword()` — it's currently `private`, promote to a shared utility rather than duplicating the character set/logic), call `operator.setPasswordHash()` (already bumps `tokenVersion`). |

**Schema note:** `platform_audit_log.organization_id` is nullable but specifically named/scoped for organization-target actions. Operator-management audit events (disable, reactivate, unlock, reset) target another operator, not an organization — add a nullable `target_operator_id UUID REFERENCES control.platform_operators(id)` column via a new migration rather than overloading `organization_id` with a different meaning.

**Effort:** medium. Genuinely less work than it looks — `unlock()` and the tokenVersion-based revocation already exist and are tested via the login path; this story is mostly the missing controller/service layer plus one new guard and one schema addition.

### 3.4 Organization user oversight

**Story:** As the platform, I need to see and manage every user inside a tenant, not just its admins.

- `identity.UserRepository` currently has no `JpaSpecificationExecutor` — plain `JpaRepository` with hand-written derived queries only. Add it, same pattern as 3.3's `PlatformOperatorRepository` change.
- `GET /platform/organizations/{id}/users?q=&role=&status=` — broadens the existing `.../admins` endpoint (which only returns `ORG_ADMIN` holders) to every role. Requires the platform-operator-authenticated request to `TenantContext.setCurrentTenant(schemaName)` before querying — same pattern already used in `OrganizationProvisioningService.createAdminUser()`, including the `try/finally { TenantContext.clear(); }` discipline.
- `POST /platform/organizations/{id}/users` — extends the existing add-admin flow. Real constraint to solve: `StaffService.createOrgAdmin()` hardcodes the `ORG_ADMIN` role lookup internally. Either add a `roleId`/`roleCode` parameter and a new `StaffService` method, or extend `createOrgAdmin()` to accept a role — the latter risks the exact "reused method shaped for a different form" problem `createOrgAdmin()`'s own why-note warns against (it exists specifically because reusing `createStaff()` there would mean passing a wall of nulls). Recommend a new, explicit method rather than overloading either existing one.
- `POST /platform/organizations/{id}/users/{userId}/reset-password` — same shape as 3.3's operator reset, applied to `identity.User` instead of `PlatformOperator`. `User` likely already has an equivalent password-set path (check `AuthService`/`PasswordResetService` for the existing pattern before writing a new one — don't duplicate temp-password generation logic a third time).
- `GET /platform/organizations/{id}/users/{userId}/activity` — reads existing `audit_log` (tenant schema) filtered by `user_id`, most recent first. No new capture mechanism — the data's already there, this is a read-only query + endpoint.
- CSV export — Should, not Must. Lowest priority in this brief; don't start it before 3.1–3.3 are done.

**Effort:** medium-large. The role-flexibility change in "add a user" is the trickiest single piece — get a second pair of eyes on the `StaffService` design before writing it, since it's touching a class with an explicit "don't reuse this for a different shape" warning already on it.

---

## Suggested ticket order

1. `PlatformOperatorRepository` + `JpaSpecificationExecutor` (trivial, unblocks 3.3's list endpoint)
2. Platform operator management (3.3) — self-contained, most of the hard logic already exists
3. Organization sector type (3.1) — small, no dependencies
4. Organization user oversight (3.4) — needs `UserRepository` Specification support first
5. Module entitlement (3.2) — largest, most architecturally sensitive (the enforcement filter), do last once the team has re-familiarized itself with `TenantFilter`'s ordering lessons
6. CSV export — whenever, it's a Should
