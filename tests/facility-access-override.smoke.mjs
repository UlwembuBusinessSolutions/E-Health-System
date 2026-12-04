import assert from "node:assert/strict";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE || "playwright");
const baseUrl = process.env.BASE_URL || "http://localhost:5173";
const browser = await chromium.launch({ headless: true, channel: "chrome" });
const context = await browser.newContext({ viewport: { width: 1440, height: 1000 } });
const token = `test.${Buffer.from(JSON.stringify({ roles: ["ORG_ADMIN"] })).toString("base64url")}.test`;
await context.addInitScript(token => {
  sessionStorage.setItem("ulwembu.tenantToken", token);
  sessionStorage.setItem("ulwembu.tenantSlug", "test");
}, token);

const facilities = [
  { id: "facility-a", name: "North Clinic", type: "CLINIC", home: true, geozoneCode: "NORTH" },
  { id: "facility-b", name: "South Clinic", type: "CLINIC", home: false, geozoneCode: "NORTH" },
];
const managedFacilities = [
  ...facilities.map(facility => ({ ...facility, code: facility.id, active: true, geofenceLatitude: null,
    geofenceLongitude: null, geofenceRadiusMeters: null, geozoneCode: facility.geozoneCode,
    dispensingFacilityId: null, address: null, phone: null, operatingHours: null })),
  { id: "facility-closed", name: "Closed Clinic", code: "OLD", type: "CLINIC", home: false, active: false,
    geofenceLatitude: null, geofenceLongitude: null, geofenceRadiusMeters: null, geozoneCode: null,
    dispensingFacilityId: null, address: null, phone: null, operatingHours: null },
];
const detail = {
  id: "staff-a", employeeNumber: "E-100", email: "worker@example.invalid", firstName: "Test", lastName: "Worker",
  contactNumber: "+27820000000", idNumber: null, department: "Clinical", designation: "Facility Manager",
  managerId: null, dateOfBirth: null, sancNumber: null, sancExpiryDate: null, hpcsaNumber: null,
  hpcsaExpiryDate: null, sapcNumber: null, sapcExpiryDate: null, emergencyContactName: null,
  emergencyContactRelationship: null, emergencyContactPhone: null, facilityId: "facility-a", status: "ACTIVE",
  profilePhotoUrl: null,
};
let activeOverrides = [];
let grantPayload;
let assignmentPayload;
await context.route("**/api/**", async route => {
  const request = route.request();
  const path = new URL(request.url()).pathname;
  if (!path.startsWith("/api/")) return route.continue();
  if (path.endsWith("/auth/me")) return route.fulfill({ json: { id: "admin", firstName: "Test", lastName: "Admin", email: "admin@example.invalid" } });
  if (path.endsWith("/organization") || path.endsWith("/public/organization")) return route.fulfill({ json: { displayName: "Test Organization", slug: "test" } });
  if (path === "/api/v1/facilities") return route.fulfill({ json: { items: facilities } });
  if (path === "/api/v1/admin/facilities") return route.fulfill({ json: { items: managedFacilities } });
  if (path === "/api/v1/admin/staff/staff-a") return route.fulfill({ json: detail });
  if (path === "/api/v1/admin/staff/staff-a/facilities" && request.method() === "GET") {
    return route.fulfill({ json: { facilityIds: ["facility-a", "facility-closed"], geozoneCodes: ["NORTH"] } });
  }
  if (path === "/api/v1/admin/staff/staff-a/facilities" && request.method() === "PUT") {
    assignmentPayload = request.postDataJSON();
    return route.fulfill({ json: assignmentPayload });
  }
  if (path === "/api/v1/admin/staff/staff-a/facility-overrides" && request.method() === "GET") {
    return route.fulfill({ json: { items: activeOverrides } });
  }
  if (path === "/api/v1/admin/staff/staff-a/facility-overrides" && request.method() === "POST") {
    grantPayload = request.postDataJSON();
    activeOverrides = [{ id: "override-a", staffUserId: "staff-a", facilityId: grantPayload.facilityId,
      grantedBy: "admin", reason: grantPayload.reason, createdAt: "2026-12-03T10:00:00Z",
      expiresAt: "2026-12-03T14:00:00Z" }];
    return route.fulfill({ json: activeOverrides[0] });
  }
  if (path === "/api/v1/admin/staff/staff-a/facility-overrides/override-a" && request.method() === "DELETE") {
    activeOverrides = [];
    return route.fulfill({ status: 204, body: "" });
  }
  return route.fulfill({ json: { items: [] } });
});

const page = await context.newPage();
page.setDefaultTimeout(10000);
const errors = [];
page.on("pageerror", error => errors.push(error.message));
try {
  await page.goto(`${baseUrl}/app/staff/staff-a/edit`);
  const closedClinic = page.getByRole("checkbox", { name: /Closed Clinic/ });
  await closedClinic.waitFor();
  assert.equal(await closedClinic.isChecked(), true, "existing inactive assignments should remain visible and selected");
  const geozone = page.getByRole("checkbox", { name: "NORTH", exact: true });
  const coverFacility = page.getByLabel("Cover facility");
  assert.equal(await coverFacility.locator('option[value="facility-b"]').count(), 0,
    "a facility already covered by an assigned geozone should not be offered for temporary cover");
  await geozone.uncheck();
  await page.getByRole("button", { name: "Save facility assignments" }).click();
  assert.deepEqual(assignmentPayload, { facilityIds: ["facility-a", "facility-closed"], geozoneCodes: [] },
    "saving a geozone change should preserve the existing inactive facility assignment");
  await page.getByRole("heading", { name: "Temporary facility cover" }).waitFor();
  await coverFacility.selectOption("facility-b");
  await page.getByLabel("Duration").selectOption("240");
  await page.getByLabel("Reason (required)").fill("Cover the evening shift at the neighbouring clinic");
  await page.getByRole("button", { name: "Grant temporary access" }).click();
  await page.getByText("Cover the evening shift at the neighbouring clinic").waitFor();
  assert.deepEqual(grantPayload, {
    facilityId: "facility-b",
    reason: "Cover the evening shift at the neighbouring clinic",
    durationMinutes: 240,
  });
  await page.getByRole("button", { name: "Revoke access" }).click();
  await page.getByText("No active temporary access.").waitFor();
  assert.deepEqual(errors, []);
  console.log("PASS: inactive assignments remain editable, and temporary facility cover can be granted and revoked.");
} finally {
  await browser.close();
}
