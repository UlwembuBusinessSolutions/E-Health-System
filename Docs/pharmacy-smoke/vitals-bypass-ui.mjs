// The consultation tab in a real browser: a visit with no vitals asks for a reason before starting,
// and a visit with vitals starts as before. Needs the clinic and doctor that prescribing.mjs creates.
import { readFileSync, mkdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { call, check, expectStatus, summary } from "./lib.mjs";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE ?? "playwright");
const { adminToken } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const stamp = Date.now().toString().slice(-6);
const WEB = process.env.WEB_BASE ?? "http://localhost:5174";
const shots = fileURLToPath(new URL("./screenshots/", import.meta.url));
mkdirSync(shots, { recursive: true });

const doctorLogin = await call("POST", "/api/v1/auth/login", { body: { email: "d.mokoena@test.example", password: "ChangeMe123!" } });
expectStatus("doctor login (run prescribing.mjs once first)", doctorLogin, 200);
const doctor = doctorLogin.body.accessToken;
const clinic = ((await call("GET", "/api/v1/facilities", { token: adminToken })).body.items ?? []).find((f) => f.name === "Test Clinic");

function saIdNumber(seed) {
  const body = `900101${String(5000 + (seed % 4000)).padStart(4, "0")}08`;
  let sum = 0;
  [...body].reverse().forEach((digit, index) => { let v = Number(digit); if (index % 2 === 0) { v *= 2; if (v > 9) v -= 9; } sum += v; });
  return body + String((10 - (sum % 10)) % 10);
}
let counter = 0;
async function newVisit(withVitals) {
  counter += 1;
  const patient = expectStatus("patient", await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: "Uri", lastName: `Vitals${stamp}${counter}`, idNumber: saIdNumber(Number(stamp.slice(-4)) + 300 + counter * 13), address: "1 Test St", contactNumber: `08255${stamp}`.slice(0, 9) + counter } }), 201);
  const visit = expectStatus("visit", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId: patient.body.id, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201);
  if (withVitals) {
    expectStatus("vitals", await call("POST", `/api/v1/visits/${visit.body.visit.id}/triage`, { token: doctor, body: { emergencySign: false, additionalObservations: { traumaPresent: false }, respiratoryRate: 16, heartRate: 78, systolicBp: 120, diastolicBp: 80, temperatureCelsius: 36.8, spo2Percent: 98, oxygenSupport: "ROOM_AIR", avpu: "ALERT", mobility: "WALKING", painScore: 1, presentingComplaint: "Cough", idempotencyKey: crypto.randomUUID() } }), 201);
  }
  return { patientId: patient.body.id, visitId: visit.body.visit.id };
}

const browser = await chromium.launch({ headless: true });
const context = await browser.newContext({ viewport: { width: 1100, height: 900 } });
await context.addInitScript(([token]) => { sessionStorage.setItem("ulwembu.tenantToken", token); sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic"); }, [doctor]);
const page = await context.newPage();
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
const open = async (v) => {
  await page.goto(`${WEB}/app/patients/${v.patientId}?visitId=${v.visitId}`, { waitUntil: "networkidle" });
  await page.getByRole("tab", { name: /Consultation/ }).click();
};

console.log("\n== A visit with vitals");
const withVitals = await newVisit(true);
await open(withVitals);
await page.getByRole("button", { name: "Start consultation" }).waitFor();
check("it offers a plain Start consultation, with no reason asked", (await page.getByText("No vitals have been taken").count()) === 0);
await page.getByRole("button", { name: "Start consultation" }).click();
await page.getByText("Draft").first().waitFor();
check("and the consultation starts", true);
check("with no 'started without vitals' note", (await page.getByText("Started without vitals").count()) === 0);

console.log("\n== A visit without vitals");
const without = await newVisit(false);
await open(without);
await page.getByText("No vitals have been taken for this visit.").waitFor();
check("the screen says no vitals were taken and offers to take them", (await page.getByRole("button", { name: "Take vitals first" }).count()) === 1);
const start = page.getByRole("button", { name: "Start without vitals" });
check("starting is disabled until a reason is chosen", await start.isDisabled());
await page.screenshot({ path: `${shots}vitals-1-ask.png` });
await page.getByLabel(/^Another reason/).check({ force: true });
check("'Another reason' asks for an explanation and stays disabled without one", (await page.getByLabel(/Add a note/).count()) === 1 && (await start.isDisabled()));
await page.getByLabel(/Add a note/).fill("Patient came with a referral letter and recent readings");
check("with an explanation it can start", await start.isEnabled());
await page.getByLabel(/^Emergency/).check({ force: true });
check("choosing Emergency needs no note", await start.isEnabled());
await start.click();
await page.getByText("Started without vitals").waitFor();
check("the consultation starts and shows it began without vitals, with the reason", (await page.getByText("Emergency", { exact: true }).count()) >= 1);
await page.screenshot({ path: `${shots}vitals-2-recorded.png` });
const saved = await call("GET", `/api/v1/visits/${without.visitId}/consultations/current`, { token: doctor });
check("the reason is saved on the record", saved.body.item?.vitalsBypassReason === "EMERGENCY");
await page.reload({ waitUntil: "networkidle" });
await page.getByRole("tab", { name: /Consultation/ }).click();
await page.getByText("Started without vitals").waitFor();
check("and is still there after a reload", true);

console.log("\n== The Vitals tab has a Take vitals button");
const forVitals = await newVisit(false);
await page.goto(`${WEB}/app/patients/${forVitals.patientId}?visitId=${forVitals.visitId}`, { waitUntil: "networkidle" });
await page.getByRole("tab", { name: /^Vitals/ }).click();
const takeVitals = page.getByRole("button", { name: "Take vitals", exact: true });
await takeVitals.waitFor();
check("the Vitals tab says no vitals yet and offers Take vitals", (await page.getByText(/No vitals captured yet/).count()) >= 1);
await page.screenshot({ path: `${shots}vitals-3-tab-button.png` });
await takeVitals.click();
await page.getByText("Emergency sign present").waitFor();
check("clicking it opens the vitals form right there, on the Vitals tab", (await page.getByRole("tab", { name: /^Vitals/ }).getAttribute("aria-selected")) === "true");
await page.getByRole("tab", { name: /Consultation/ }).click();
await page.getByRole("button", { name: "Take vitals first" }).click();
check("'Take vitals first' on the consultation jumps to the Vitals tab", (await page.getByRole("tab", { name: /^Vitals/ }).getAttribute("aria-selected")) === "true");

await page.setViewportSize({ width: 390, height: 844 });
const third = await newVisit(false);
await open(third);
await page.getByText("No vitals have been taken for this visit.").waitFor();
check("the reason form fits a phone with no sideways scrolling", (await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)) <= 1);
check("no JavaScript errors", errors.length === 0, errors.join(" | "));
await browser.close();
summary();
