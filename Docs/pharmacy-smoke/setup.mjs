// Creates (or re-uses) the minimum world the pharmacy flows need, through the app's own API:
// org admin -> pharmacy facility -> licensed pharmacists. Safe to re-run. Writes state.json.
import { writeFileSync } from "node:fs";
import { call, check, expectStatus, summary, TENANT } from "./lib.mjs";

const ops = await call("POST", "/platform/auth/login", { tenant: false, body: { email: "ops@ulwembu.example", password: "ChangeMe123!" } });
expectStatus("platform operator login", ops, 200);
const platform = { headers: { "X-Platform-Key": ops.body.accessToken }, tenant: false };

const orgs = await call("GET", "/platform/organizations", platform);
const orgList = Array.isArray(orgs.body) ? orgs.body : (orgs.body.items ?? orgs.body.organizations ?? []);
const org = orgList.find((o) => o.slug === TENANT);
check("demo-clinic organisation found", !!org, JSON.stringify(orgs.body).slice(0, 200));

const existing = await call("GET", `/platform/organizations/${org.id}/admins`, platform);
const adminRow = (existing.body.items ?? existing.body.admins ?? []).find((a) => a.email === "admin@test.example");
let adminPassword;
if (adminRow) {
  const reset = await call("POST", `/platform/organizations/${org.id}/admins/${adminRow.id ?? adminRow.userId}/reset-password`, platform);
  expectStatus("admin password reset", reset, 200);
  adminPassword = reset.body.temporaryPassword;
} else {
  const created = await call("POST", `/platform/organizations/${org.id}/admins`, {
    ...platform,
    body: { admins: [{ firstName: "Test", lastName: "Admin", employeeNumber: "EMP-A1", email: "admin@test.example",
      contactNumber: "0821234567", gender: "MALE" }] },
  });
  expectStatus("org admin created", created, 201);
  adminPassword = created.body.admins[0].temporaryPassword;
}

const login = await call("POST", "/api/v1/auth/login", { body: { email: "admin@test.example", password: adminPassword } });
expectStatus("admin login", login, 200);
const adminToken = login.body.accessToken;

const facilities = await call("GET", "/api/v1/facilities", { token: adminToken });
let facility = (facilities.body.items ?? facilities.body).find?.((f) => f.name === "Main Pharmacy");
if (!facility) {
  const created = await call("POST", "/api/v1/facilities", { token: adminToken, body: { name: "Main Pharmacy", code: "PHARM1", type: "PHARMACY" } });
  expectStatus("facility created", created, 201);
  facility = created.body;
}
check("facility ready", !!facility?.id);
const facilityId = facility.id;

const roles = await call("GET", "/api/v1/roles", { token: adminToken });
const roleList = roles.body.items ?? roles.body;
const roleId = roleList.find((r) => r.name === "Pharmacist")?.id;
check("Pharmacist role found", !!roleId, JSON.stringify(roles.body).slice(0, 200));

async function pharmacist(first, email, employeeNumber, sapc, phone) {
  let session = await call("POST", "/api/v1/auth/login", { body: { email, password: "ChangeMe123!" } });
  if (session.status !== 200) {
    const created = await call("POST", "/api/v1/admin/staff", {
      token: adminToken,
      body: { firstName: first, lastName: "Pharmacist", employeeNumber, email, contactNumber: phone, gender: "FEMALE",
        facilityId, roleId, sapcNumber: sapc, sapcExpiryDate: "2030-01-01", temporaryPassword: "ChangeMe123!" },
    });
    expectStatus(`pharmacist ${email} created`, created, 201);
    session = await call("POST", "/api/v1/auth/login", { body: { email, password: "ChangeMe123!" } });
  }
  expectStatus(`pharmacist ${email} login`, session, 200);
  return { id: session.body.user.id, token: session.body.accessToken };
}

const p1 = await pharmacist("Kay", "k.sithole@test.example", "EMP-P1", "SP-TEST-000456", "0829876543");
const p2 = await pharmacist("Rae", "r.nemukula@test.example", "EMP-P2", "SP-TEST-000789", "0829876544");

writeFileSync(new URL("./state.json", import.meta.url), JSON.stringify({ facilityId, p1, p2, adminToken }, null, 2));
summary();
