// The consultation tab for a patient who was sent away and came back on a new visit: the doctor is offered the
// earlier consultation, can carry on from it, or can say it is a new problem. Needs the clinic and doctor that
// prescribing.mjs creates.
import { readFileSync, mkdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { call, check, expectStatus, summary } from "./lib.mjs";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE ?? "playwright");
const { adminToken, facilityId: pharmacyId } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const WEB = process.env.WEB_BASE ?? "http://localhost:5174";
const stamp = Date.now().toString().slice(-6);
const shots = fileURLToPath(new URL("./screenshots/", import.meta.url));
mkdirSync(shots, { recursive: true });

const doctorLogin = await call("POST", "/api/v1/auth/login", { body: { email: "d.mokoena@test.example", password: "ChangeMe123!" } });
expectStatus("doctor login (run prescribing.mjs once first)", doctorLogin, 200);
const doctor = doctorLogin.body.accessToken;
const clinic = ((await call("GET", "/api/v1/facilities", { token: adminToken })).body.items ?? []).find((f) => f.name === "Test Clinic");
const api = (method, path, opts = {}) => call(method, path, { token: doctor, ...opts });

function saIdNumber(seed) {
  // A random birth date as well as a sequence number: the scratch database fills up with earlier runs' patients.
  const pick = (low, high) => String(low + Math.floor(Math.random() * (high - low + 1))).padStart(2, "0");
  const body = `${pick(40, 99)}${pick(1, 12)}${pick(1, 28)}${String(5000 + (seed % 4000)).padStart(4, "0")}08`;
  let sum = 0;
  [...body].reverse().forEach((digit, index) => { let v = Number(digit); if (index % 2 === 0) { v *= 2; if (v > 9) v -= 9; } sum += v; });
  return body + String((10 - (sum % 10)) % 10);
}
// A patient who was consulted, sent to the pharmacy facility and brought back to the clinic on a new visit.
async function patientWhoCameBack(lastName) {
  const patient = expectStatus("patient", await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: "Back", lastName: `${lastName}${stamp}`, idNumber: saIdNumber(Math.floor(Math.random() * 4000)), address: "1 Test St", contactNumber: `08288${stamp}`.slice(0, 9) + "1" } }), 201).body;
  const firstVisit = expectStatus("visit", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId: patient.id, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201).body.visit.id;
  expectStatus("vitals", await api("POST", `/api/v1/visits/${firstVisit}/triage`, { body: { emergencySign: false, additionalObservations: { traumaPresent: false }, respiratoryRate: 16, heartRate: 78, systolicBp: 120, diastolicBp: 80, temperatureCelsius: 36.8, spo2Percent: 98, oxygenSupport: "ROOM_AIR", avpu: "ALERT", mobility: "WALKING", painScore: 1, presentingComplaint: "Cough for three days", idempotencyKey: crypto.randomUUID() } }), 201);
  const first = expectStatus("start", await api("POST", `/api/v1/visits/${firstVisit}/consultations`, { body: {} }), 201).body;
  expectStatus("notes", await api("PATCH", `/api/v1/consultations/${first.id}`, { body: { relevantHistory: "Cough for three days", allergyStatus: "NONE_KNOWN", examinationNotes: "Chest clear", investigationsNotes: "Chest x-ray ordered", treatmentPlan: "Review after the x-ray" } }), 200);
  const bronchitis = (await api("GET", "/api/v1/diagnoses?q=bronch")).body.items[0];
  expectStatus("diagnosis", await api("POST", `/api/v1/consultations/${first.id}/diagnoses`, { body: { diagnosisId: bronchitis.id, isPrimary: true, certainty: "PROVISIONAL" } }), 201);
  expectStatus("sign", await api("POST", `/api/v1/consultations/${first.id}/sign`, { body: { outcome: "REFER_OR_TRANSFER", destinationFacilityId: pharmacyId } }), 200);
  const queue = await call("GET", `/api/v1/queue?facilityId=${pharmacyId}&search=${encodeURIComponent(patient.lastName)}`, { token: adminToken });
  const entry = queue.body.items.find((item) => item.patientId === patient.id);
  const back = expectStatus("transfer back", await call("POST", `/api/v1/queue/tokens/${entry.token.id}/transfer`, { token: adminToken, body: { destinationFacilityId: clinic.id, reason: "back to the doctor" } }), 200);
  return { patientId: patient.id, visitId: back.body.token.visitId };
}

const browser = await chromium.launch({ headless: true });
const context = await browser.newContext({ viewport: { width: 1100, height: 1100 } });
await context.addInitScript(([token]) => { sessionStorage.setItem("ulwembu.tenantToken", token); sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic"); }, [doctor]);
const page = await context.newPage();
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
const open = async (p) => {
  await page.goto(`${WEB}/app/patients/${p.patientId}?visitId=${p.visitId}`, { waitUntil: "networkidle" });
  await page.getByRole("tab", { name: /Consultation/ }).click();
};

console.log("\n== The offer");
const returning = await patientWhoCameBack("Returning");
await open(returning);
const offer = page.getByRole("region", { name: "Earlier consultation" });
await offer.waitFor();
check("the doctor is told the patient was already seen, with where and what was decided", (await offer.getByText(/Test Clinic/).count()) >= 1 && (await offer.getByText(/Referred to another facility/).count()) >= 1);
check("with the diagnosis and its code", (await offer.getByText("J20.9").count()) === 1 && (await offer.getByText("Acute bronchitis").count()) === 1);
check("and that the vitals carry over", (await offer.getByText(/They carry over/).count()) === 1);
check("it does not ask for a reason to skip vitals", (await page.getByText("No vitals have been taken").count()) === 0);
await page.screenshot({ path: `${shots}continue-1-offer.png` });

console.log("\n== Start a new problem instead");
await offer.getByRole("button", { name: "Start a new problem" }).click();
await page.getByText("No vitals have been taken for this visit.").waitFor();
check("a new problem is the normal start, which asks about vitals", (await page.getByRole("button", { name: "Start without vitals" }).count()) === 1);
await page.getByRole("button", { name: "Back to the earlier consultation" }).click();
await offer.waitFor();
check("and the doctor can go back to the earlier consultation", true);

console.log("\n== Continue");
await offer.getByRole("button", { name: "Continue this consultation" }).click();
await page.getByText("Continued from an earlier consultation").waitFor();
check("the consultation starts as a draft with a note saying where it came from", (await page.getByText("Draft").count()) >= 1 && (await page.getByText(/Test Clinic/).count()) >= 1);
check("the earlier vitals are shown", (await page.getByText(/HR 78 · BP 120\/80 · Temp 36.8 °C · SpO₂ 98%/).count()) === 1);
check("the presenting complaint comes from the earlier visit", (await page.getByText("Cough for three days").count()) >= 1);
check("there is no 'started without vitals' note", (await page.getByText("Started without vitals").count()) === 0);
check("the notes are filled in", (await page.getByLabel("Examination & clinical notes").inputValue().catch(() => "")) === "Chest clear" || (await page.locator("textarea").evaluateAll((boxes) => boxes.map((box) => box.value))).includes("Chest clear"));
check("and the diagnosis is there with its code", (await page.getByText("J20.9", { exact: true }).count()) >= 1);
await page.screenshot({ path: `${shots}continue-2-draft.png` });
await page.reload({ waitUntil: "networkidle" });
await page.getByRole("tab", { name: /Consultation/ }).click();
await page.getByText("Continued from an earlier consultation").waitFor();
check("the note is still there after a reload", true);
check("and the offer is gone", (await page.getByRole("region", { name: "Earlier consultation" }).count()) === 0);

console.log("\n== A phone");
await page.setViewportSize({ width: 390, height: 844 });
const second = await patientWhoCameBack("Phone");
await open(second);
await page.getByRole("region", { name: "Earlier consultation" }).waitFor();
check("the offer fits without sideways scrolling", (await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)) <= 1);
check("no JavaScript errors", errors.length === 0, errors.join(" | "));
await browser.close();
summary();
