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
  { id: "facility-a", name: "North Clinic", type: "CLINIC", home: true, active: true, geozoneCode: "NORTH" },
  { id: "facility-b", name: "South Clinic", type: "CLINIC", home: false, active: true, geozoneCode: "NORTH" },
];
let createdStaff;
let geofenceHeadersSeen;
await context.route("**/api/**", async route => {
  const path = new URL(route.request().url()).pathname;
  if (!path.startsWith("/api/")) return route.continue();
  if (path.endsWith("/auth/me")) return route.fulfill({ json: { id: "admin", firstName: "Test", lastName: "Admin", email: "admin@example.invalid" } });
  if (path.endsWith("/organization") || path.endsWith("/public/organization")) return route.fulfill({ json: { displayName: "Test Organization", slug: "test" } });
  if (path === "/api/v1/admin/facilities") return route.fulfill({ json: { items: facilities } });
  if (path === "/api/v1/roles") return route.fulfill({ json: { items: [{ id: "role-a", name: "Nurse" }] } });
  if (path === "/api/v1/geofence-probe") {
    geofenceHeadersSeen = route.request().headers();
    return route.fulfill({ json: { ok: true } });
  }
  if (path === "/api/v1/admin/staff" && route.request().method() === "POST") {
    createdStaff = route.request().postDataJSON();
    return route.fulfill({ json: { id: "staff-a", employeeNumber: createdStaff.employeeNumber, email: createdStaff.email,
      firstName: createdStaff.firstName, lastName: createdStaff.lastName, facilityId: createdStaff.facilityId,
      mustChangePassword: true } });
  }
  return route.fulfill({ json: { items: [] } });
});
await context.route("**/actuator/health", route => route.fulfill({ json: { status: "UP" } }));

const page = await context.newPage();
page.setDefaultTimeout(10000);
const errors = [];
const consoleErrors = [];
page.on("pageerror", error => errors.push(error.message));
page.on("console", message => { if (message.type() === "error") consoleErrors.push(message.text()); });
try {
  await page.goto(`${baseUrl}/app/staff/new`);
  await page.waitForTimeout(1500);
  await page.getByLabel("First name").fill("Test");
  await page.getByLabel("Last name").fill("Worker");
  await page.getByLabel("Employee number").fill("E-TEST-2");
  await page.getByLabel("Email").fill("worker@example.invalid");
  await page.getByLabel("Contact number").fill("+27821234567");
  await page.getByLabel("Gender").selectOption("FEMALE");
  await page.locator('select[name="facilityId"]').selectOption("facility-a");
  await page.getByLabel("Role").selectOption("role-a");
  const additionalFacility = page.getByLabel("South Clinic");
  await additionalFacility.evaluate(element => element.click());
  await page.waitForFunction(() => [...document.querySelectorAll("label")]
    .find(label => label.textContent.trim() === "South Clinic")?.querySelector("input")?.checked === true);
  assert.equal(await additionalFacility.isChecked(), true, "additional facility checkbox should be selectable");
  await page.getByText("Additional assigned geozones").waitFor();
  await page.getByText("NORTH", { exact: true }).waitFor();
  const geozoneLabel = page.getByText("NORTH", { exact: true });
  await geozoneLabel.evaluate(element => element.closest("label")?.querySelector("input")?.click());
  assert.equal(await geozoneLabel.evaluate(element => element.closest("label")?.querySelector("input")?.checked), true,
    "whole-geozone assignment checkbox should be selectable");
  await page.locator('input[name="temporaryPassword"]').fill("TestPass123");
  await page.locator('input[name="confirmTemporaryPassword"]').fill("TestPass123");
  await page.getByRole("button", { name: "Create staff account" }).click();
  assert.ok(createdStaff, "staff creation request should be sent");
  assert.equal(createdStaff.facilityId, "facility-a", "home facility should be submitted");
  assert.deepEqual(createdStaff.additionalFacilityIds, ["facility-b"], "additional facility assignment should be submitted");
  assert.deepEqual(createdStaff.additionalGeozoneCodes, ["NORTH"], "whole-geozone assignment should be submitted");
  await page.evaluate(async () => {
    Object.defineProperty(navigator, "geolocation", { configurable: true, value: {
      getCurrentPosition: success => success({ coords: { latitude: -25.7485, longitude: 28.2293, accuracy: 20 } }),
    } });
    const { apiClient } = await import("/src/shared/api/client.ts");
    const token = `test.${btoa(JSON.stringify({ roles: ["Nurse"] })).replace(/=/g, "")}.test`;
    await apiClient.get("/api/v1/geofence-probe", { headers: { Authorization: `Bearer ${token}`, "X-Tenant-ID": "test" } });
  });
  assert.equal(geofenceHeadersSeen?.["x-geofence-latitude"], "-25.7485", "device latitude should accompany tenant requests");
  assert.equal(geofenceHeadersSeen?.["x-geofence-longitude"], "28.2293", "device longitude should accompany tenant requests");
  assert.equal(geofenceHeadersSeen?.["x-geofence-accuracy"], "20", "device accuracy should accompany tenant requests");
  assert.deepEqual(errors, [], "the page should have no runtime errors");
  assert.deepEqual(consoleErrors, [], "the page should have no browser console errors");
  console.log("PASS: staff creation submits the home facility, additional facility, and geozone assignments.");
} finally {
  await browser.close();
}
