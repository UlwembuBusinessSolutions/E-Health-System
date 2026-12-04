// Conditional head-circumference capture against the current PHC Vitals flow.
import assert from "node:assert/strict";
const { chromium } = await import(process.env.PLAYWRIGHT_MODULE || "playwright");
const browser = await chromium.launch({ headless: true, channel: process.env.PLAYWRIGHT_CHANNEL || "chrome" });
const context = await browser.newContext({ viewport: { width: 1440, height: 1000 } });
const token = `test.${Buffer.from(JSON.stringify({ roles: ["Professional Nurse"] })).toString("base64url")}.test`;
await context.addInitScript((value) => {
  sessionStorage.setItem("ulwembu.tenantToken", value);
  sessionStorage.setItem("ulwembu.tenantSlug", "vitals-test");
}, token);
const dates = { infant: "2025-06-01", older: "2023-06-01" };
const submitted = [];
await context.route("**/api/**", async (route) => {
  const url = new URL(route.request().url());
  const path = url.pathname;
  if (!path.startsWith("/api/v1/")) return route.continue();
  let result = { items: [] };
  if (path.endsWith("/auth/me")) result = { id: "nurse-1", firstName: "Test", lastName: "Nurse", email: "nurse@example.invalid", role: "Professional Nurse" };
  else if (path.endsWith("/organization")) result = { displayName: "Test Clinic", shortName: "Test", slug: "vitals-test" };
  else if (path === "/api/v1/facilities") result = { items: [{ id: "facility-1", name: "Test Clinic", type: "CLINIC", home: true }] };
  else if (path === "/api/v1/service-streams") result = { items: [{ code: "GENERAL", name: "General", description: null, ticketLetter: "G", colour: "#000000", sortOrder: 1, active: true, subStreams: [] }] };
  else if (path === "/api/v1/consultation-rooms") result = { items: [] };
  else if (path === "/api/v1/visits/list") result = { items: [], page: 0, size: 100, totalItems: 0, hasMore: false };
  else if (/^\/api\/v1\/visits\/(infant|older)$/.test(path)) {
    const id = path.split("/").at(-1);
    result = { id, visitNumber: `VST-${id.toUpperCase()}`, patientId: `patient-${id}`, facilityId: "facility-1", visitType: "NEW", serviceStream: "GENERAL", subStreamId: null, referredBy: "SELF", firstStop: "VITALS", consultationRoomId: null, patientCategory: "UNDER_5", visitDateTime: new Date().toISOString(), smsMobileNumber: null, smsStatus: "NOT_CONFIGURED" };
  } else if (/^\/api\/v1\/visits\/number\//.test(path)) {
    const id = url.pathname.endsWith("INFANT") ? "infant" : "older";
    result = { visitId: id, visitNumber: `VST-${id.toUpperCase()}`, visitDateTime: new Date().toISOString(), facilityId: "facility-1", facilityName: "Test Clinic", serviceStream: "GENERAL", firstStop: "VITALS", consultationRoomId: null, patient: { id: `patient-${id}`, mpiNumber: `TEST-${id}`, firstName: "Test", lastName: "Patient", dateOfBirth: dates[id], gender: "MALE" }, tokenCode: "G001", tokenStatus: "WAITING" };
  } else if (/^\/api\/v1\/visits\/(infant|older)\/triage$/.test(path)) result = { items: [], capturedByNames: {} };
  else if (/^\/api\/v1\/visits\/(infant|older)\/vitals$/.test(path) && route.request().method() === "POST") {
    submitted.push(route.request().postDataJSON());
    result = { id: `reading-${submitted.length}`, visitId: path.split("/")[4], form: "PHC_VITALS", status: "ACTIVE", capturedByUserId: "nurse-1", observedAt: new Date().toISOString(), recordedAt: new Date().toISOString(), ...submitted.at(-1) };
  }
  await route.fulfill({ json: result });
});
const page = await context.newPage();
page.setDefaultTimeout(10000);
const errors = [];
page.on("pageerror", (error) => errors.push(error.message));
try {
  for (const scenario of [
    { id: "infant", expectField: true, indicated: false },
    { id: "older", expectField: false, indicated: true },
  ]) {
    await page.goto(`${process.env.VITALS_UI_URL || "http://127.0.0.1:5178"}/app/clinical/vitals?visitId=${scenario.id}`);
    const headField = page.getByLabel("Head circumference", { exact: true });
    const indication = page.getByRole("checkbox", { name: "Head circumference is clinically indicated" });
    if (scenario.expectField) {
      await headField.waitFor();
      assert.equal(await indication.count(), 0, "under-24-month capture needs no clinical indication");
    } else {
      await indication.waitFor();
      assert.equal(await headField.count(), 0, "older patients do not see the measurement until indicated");
      await indication.check();
      await headField.waitFor();
    }
    await headField.fill("45");
    await page.getByRole("radiogroup", { name: /Does the patient have allergies/ }).getByRole("radio", { name: "No", exact: true }).click();
    await page.getByRole("button", { name: "Save vitals", exact: true }).click();
    await page.getByRole("heading", { name: "Vitals saved", exact: true }).waitFor();
    const payload = submitted.at(-1);
    assert.equal(payload.observations.headCircumferenceCm, 45);
    assert.equal(payload.observations.headCircumferenceClinicallyIndicated, scenario.indicated);
  }
  console.log("PASS: under-24-month head circumference is available routinely; older-patient capture requires and submits clinical indication.");
} catch (error) {
  console.error("PAGE", (await page.locator("body").innerText()).slice(-1800));
  throw error;
} finally {
  await browser.close();
}
