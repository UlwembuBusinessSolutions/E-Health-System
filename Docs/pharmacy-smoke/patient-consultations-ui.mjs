// The Consultation tab lists every consultation the patient has had, with diagnoses. A doctor can search
// them by diagnosis, open a signed one from another visit (Amend is there), and carry on editing a draft,
// even when no visit is active. Needs the clinic and doctor that prescribing.mjs creates.
import { readFileSync, mkdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { call, check, expectStatus, summary } from "./lib.mjs";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE ?? "playwright");
const { adminToken } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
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
  const pick = (low, high) => String(low + Math.floor(Math.random() * (high - low + 1))).padStart(2, "0");
  const body = `${pick(40, 99)}${pick(1, 12)}${pick(1, 28)}${String(5000 + (seed % 4000)).padStart(4, "0")}08`;
  let sum = 0;
  [...body].reverse().forEach((digit, index) => { let v = Number(digit); if (index % 2 === 0) { v *= 2; if (v > 9) v -= 9; } sum += v; });
  return body + String((10 - (sum % 10)) % 10);
}
const patient = expectStatus("patient", await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: "Hist", lastName: `Browser${stamp}`, idNumber: saIdNumber(Math.floor(Math.random() * 4000)), address: "1 Test St", contactNumber: `08211${stamp}`.slice(0, 9) + "1" } }), 201).body;
const openVisit = async () => expectStatus("visit", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId: patient.id, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201).body.visit.id;
const vitals = (visitId) => api("POST", `/api/v1/visits/${visitId}/triage`, { body: { emergencySign: false, additionalObservations: { traumaPresent: false }, respiratoryRate: 16, heartRate: 78, systolicBp: 120, diastolicBp: 80, temperatureCelsius: 36.8, spo2Percent: 98, oxygenSupport: "ROOM_AIR", avpu: "ALERT", mobility: "WALKING", painScore: 1, presentingComplaint: "Cough", idempotencyKey: crypto.randomUUID() } });

const firstVisit = await openVisit();
expectStatus("vitals", await vitals(firstVisit), 201);
const first = expectStatus("start", await api("POST", `/api/v1/visits/${firstVisit}/consultations`, { body: {} }), 201).body;
expectStatus("notes", await api("PATCH", `/api/v1/consultations/${first.id}`, { body: { allergyStatus: "NONE_KNOWN", examinationNotes: "Chest clear" } }), 200);
const bronchitis = (await api("GET", "/api/v1/diagnoses?q=bronch")).body.items[0];
expectStatus("diagnosis", await api("POST", `/api/v1/consultations/${first.id}/diagnoses`, { body: { diagnosisId: bronchitis.id, isPrimary: true, certainty: "CONFIRMED" } }), 201);
expectStatus("sign", await api("POST", `/api/v1/consultations/${first.id}/sign`, { body: { outcome: "FINISH_NO_MEDICATION" } }), 200);
const secondVisit = await openVisit();
expectStatus("vitals", await vitals(secondVisit), 201);
const second = expectStatus("start", await api("POST", `/api/v1/visits/${secondVisit}/consultations`, { body: {} }), 201).body;
expectStatus("notes", await api("PATCH", `/api/v1/consultations/${second.id}`, { body: { allergyStatus: "NONE_KNOWN", examinationNotes: "Muscle spasm" } }), 200);
expectStatus("diagnosis", await api("POST", `/api/v1/consultations/${second.id}/diagnoses`, { body: { diagnosisText: `Strained back ${stamp}`, isPrimary: true, certainty: "PROVISIONAL" } }), 201);

const browser = await chromium.launch({ headless: true });
const context = await browser.newContext({ viewport: { width: 1100, height: 1200 } });
await context.addInitScript(([token]) => { sessionStorage.setItem("ulwembu.tenantToken", token); sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic"); }, [doctor]);
const page = await context.newPage();
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
const open = async (withVisit) => {
  await page.goto(`${WEB}/app/patients/${patient.id}${withVisit ? `?visitId=${secondVisit}` : ""}`, { waitUntil: "networkidle" });
  await page.getByRole("tab", { name: /Consultation/ }).click();
};
const rows = () => page.getByRole("region", { name: /All consultations/ }).getByRole("listitem");

console.log("\n== The list");
await open(true);
await page.getByRole("heading", { name: /All consultations \(2\)/ }).waitFor();
check("it lists both consultations", (await rows().count()) === 2);
check("the newest first, marked as the one open now", (await rows().first().getByText("Open now").count()) === 1 && (await rows().first().getByText("In progress").count()) === 1);
check("each with its diagnoses and codes", (await rows().last().getByText("J20.9").count()) === 1 && (await rows().first().getByText(`Strained back ${stamp}`).count()) === 1);
check("and its status and where it was", (await rows().last().getByText("Signed").count()) === 1 && (await rows().last().getByText(/Test Clinic/).count()) === 1);
await page.screenshot({ path: `${shots}history-1-list.png`, fullPage: true });

console.log("\n== Search by diagnosis");
const search = page.getByRole("searchbox", { name: "Search by diagnosis" });
await search.fill("bronch");
check("typing a diagnosis narrows the list", (await rows().count()) === 1 && (await rows().first().getByText("J20.9").count()) === 1);
await search.fill("j20");
check("a code works too", (await rows().count()) === 1);
await search.fill("zzzz");
check("no match says so", (await page.getByText("No consultation has that diagnosis.").count()) === 1);
await search.fill("");

console.log("\n== Open a signed consultation from another visit");
await rows().last().getByRole("button", { name: "Open" }).click();
await page.getByText(/Showing the consultation from/).waitFor();
await page.getByText(/Signed — Finish without medication/).waitFor();
check("it shows that consultation, signed, with Amend available", (await page.getByRole("button", { name: "Amend", exact: true }).count()) === 1);
check("and a way back", (await page.getByRole("button", { name: "Back to this visit" }).count()) === 1);
check("the list marks it as the one open now", (await rows().last().getByText("Open now").count()) === 1 && (await rows().first().getByRole("button", { name: "Continue editing" }).count()) === 1);
await page.screenshot({ path: `${shots}history-2-open-signed.png` });
await page.getByRole("button", { name: "Back to this visit" }).click();
await page.getByRole("button", { name: "Sign & choose next step" }).waitFor();
check("going back shows the draft being worked on", (await page.getByText(/Showing the consultation from/).count()) === 0);

console.log("\n== No visit open: still reachable");
await open(false);
await page.getByText(/Start a visit from the Overview tab/).waitFor();
await page.getByRole("heading", { name: /All consultations \(2\)/ }).waitFor();
check("with no visit, the doctor is told to start one and the list is there", (await rows().count()) === 2);
await rows().first().getByRole("button", { name: "Continue editing" }).click();
await page.getByRole("button", { name: "Sign & choose next step" }).waitFor();
check("a draft can be carried on from the list", (await page.locator("textarea").evaluateAll((boxes) => boxes.map((box) => box.value))).includes("Muscle spasm"));
check("with a Close button to return", (await page.getByRole("button", { name: "Close", exact: true }).count()) === 1);
await page.screenshot({ path: `${shots}history-3-no-visit-draft.png` });

console.log("\n== Finding it again from the Patients page and the dashboard");
for (const [name, path] of [["Patients page", "/app/patients"], ["dashboard", "/app"]]) {
  await page.goto(`${WEB}${path}`, { waitUntil: "networkidle" });
  const inProgress = page.getByRole("region", { name: /Consultations in progress/ });
  await inProgress.waitFor();
  check(`the ${name} lists the unsigned consultation with the patient`, (await inProgress.getByText(`Hist Browser${stamp}`).count()) === 1);
}
await page.goto(`${WEB}/app/patients`, { waitUntil: "networkidle" });
await page.getByRole("region", { name: /Consultations in progress/ }).getByRole("link", { name: new RegExp(`Hist Browser${stamp}`) }).click();
await page.getByRole("button", { name: "Sign & choose next step" }).waitFor();
check("clicking it opens the patient straight onto that consultation, ready to edit", (await page.locator("textarea").evaluateAll((boxes) => boxes.map((box) => box.value))).includes("Muscle spasm"));
await page.screenshot({ path: `${shots}history-4-reopened.png` });

console.log("\n== A phone");
await page.setViewportSize({ width: 390, height: 844 });
await open(true);
await page.getByRole("heading", { name: /All consultations/ }).waitFor();
await page.waitForTimeout(500);
const overflow = await page.evaluate(() => {
  const clipped = (el) => { for (let n = el.parentElement; n; n = n.parentElement) { const x = getComputedStyle(n).overflowX; if (x === "auto" || x === "scroll" || x === "hidden") return true; } return false; };
  return { by: document.documentElement.scrollWidth - window.innerWidth, culprits: [...document.querySelectorAll("body *")].filter((el) => el.getBoundingClientRect().right > window.innerWidth + 1 && !clipped(el)).slice(0, 5).map((el) => el.tagName + "." + String(el.className).slice(0, 50) + " " + Math.round(el.getBoundingClientRect().right)) };
});
if (overflow.by > 1) console.log(JSON.stringify(overflow));
check("the list fits without sideways scrolling", (await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)) <= 1);
check("no JavaScript errors", errors.length === 0, errors.join(" | "));
await browser.close();
summary();
