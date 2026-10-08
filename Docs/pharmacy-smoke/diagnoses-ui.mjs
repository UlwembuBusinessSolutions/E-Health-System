// The consultation's Diagnoses box in a real browser: results appear as the doctor types, picking one adds it
// with its ICD-10 code, and a name that is not there can be added as a new diagnosis. Needs the clinic and
// doctor that prescribing.mjs creates.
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
  // A random birth date as well as a sequence number: the scratch database fills up with earlier runs' patients.
  const pick = (low, high) => String(low + Math.floor(Math.random() * (high - low + 1))).padStart(2, "0");
  const body = `${pick(40, 99)}${pick(1, 12)}${pick(1, 28)}${String(5000 + (seed % 4000)).padStart(4, "0")}08`;
  let sum = 0;
  [...body].reverse().forEach((digit, index) => { let v = Number(digit); if (index % 2 === 0) { v *= 2; if (v > 9) v -= 9; } sum += v; });
  return body + String((10 - (sum % 10)) % 10);
}
const patient = expectStatus("patient", await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: "Dia", lastName: `Search${stamp}`, idNumber: saIdNumber(Math.floor(Math.random() * 4000)), address: "1 Test St", contactNumber: `08266${stamp}`.slice(0, 9) + "1" } }), 201);
const visit = expectStatus("visit", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId: patient.body.id, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201);
const consultation = expectStatus("consultation", await call("POST", `/api/v1/visits/${visit.body.visit.id}/consultations`, { token: doctor, body: { vitalsBypassReason: "FOLLOW_UP_NO_CHANGE" } }), 201);
const current = async () => (await call("GET", `/api/v1/visits/${visit.body.visit.id}/consultations/current`, { token: doctor })).body.item;

const browser = await chromium.launch({ headless: true });
const context = await browser.newContext({ viewport: { width: 1100, height: 1000 } });
await context.addInitScript(([token]) => { sessionStorage.setItem("ulwembu.tenantToken", token); sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic"); }, [doctor]);
const page = await context.newPage();
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
await page.goto(`${WEB}/app/patients/${patient.body.id}?visitId=${visit.body.visit.id}`, { waitUntil: "networkidle" });
await page.getByRole("tab", { name: /Consultation/ }).click();
const box = page.getByRole("combobox", { name: "Add diagnosis" });
await box.waitFor();

console.log("\n== Search as you type");
await box.fill("b");
check("one letter shows no list", (await page.getByRole("listbox").count()) === 0);
await box.fill("bronch");
await page.getByRole("option", { name: /Acute bronchitis/ }).waitFor();
check("typing a name lists the standard diagnosis with its code", (await page.getByRole("option", { name: /J20\.9.*Acute bronchitis/ }).count()) === 1);
check("a name that is not exact also offers to add what was typed", (await page.getByRole("option", { name: /Add .bronch. as a new diagnosis/ }).count()) === 1);
await page.screenshot({ path: `${shots}diagnoses-1-search.png` });
await box.fill("j20");
await page.getByRole("option", { name: /J20\.9/ }).waitFor();
check("typing a code finds it too", true);

console.log("\n== Pick one");
await page.getByRole("option", { name: /J20\.9/ }).click();
await page.getByText("J20.9", { exact: true }).first().waitFor();
check("picking adds it straight away, showing its code", (await page.getByText("Acute bronchitis").count()) >= 1);
check("and the box is cleared for the next one", (await box.inputValue()) === "");
let saved = (await current()).diagnoses;
check("saved with the catalogue link and ICD-10 coding", saved.length === 1 && saved[0].code === "J20.9" && saved[0].codingSystem === "ICD-10" && !!saved[0].diagnosisId && saved[0].isPrimary, JSON.stringify(saved));

console.log("\n== Add one that is not there");
const newName = `Tick bite fever ${stamp}`;
await box.fill(newName);
const addNew = page.getByRole("option", { name: new RegExp(`Add .${newName}. as a new diagnosis`) });
await addNew.waitFor();
await page.screenshot({ path: `${shots}diagnoses-2-add-new.png` });
await box.press("ArrowDown");
check("it is the only choice, so the keyboard lands on it", (await addNew.getAttribute("aria-selected")) === "true");
await box.press("Enter");
await page.getByText(newName, { exact: true }).first().waitFor();
saved = (await current()).diagnoses;
const added = saved.find((d) => d.diagnosisText === newName);
check("Enter adds it as a new diagnosis with no code, still linked to the catalogue", added && added.code === null && added.codingSystem === "CUSTOM" && !!added.diagnosisId && !added.isPrimary, JSON.stringify(added));
const search = await call("GET", `/api/v1/diagnoses?q=${encodeURIComponent(newName)}`, { token: doctor });
check("it now shows up when searching", search.body.items.some((d) => d.id === added.diagnosisId && d.source === "CUSTOM"));

console.log("\n== Search finds the new one");
await box.fill(`tick bite fever ${stamp}`);
await page.getByRole("option", { name: new RegExp(`${newName}.*Added by clinic`) }).waitFor();
check("another doctor typing it sees it listed as added by the clinic, with no add option", (await page.getByRole("option", { name: /as a new diagnosis/ }).count()) === 0);
await box.fill("");

console.log("\n== Typed text is not lost at signing");
const typedAtSigning = `Sore throat unspecified ${stamp}`;
await box.fill(typedAtSigning);
await page.getByRole("button", { name: "Sign & choose next step" }).click();
await page.getByRole("button", { name: /Finish without medication/ }).click();
await page.waitForTimeout(1500);
const afterSign = await current();
check("a diagnosis typed but not added is still recorded when the consultation is signed", afterSign?.diagnoses?.some((d) => d.diagnosisText === typedAtSigning) ?? false, JSON.stringify(afterSign?.status));

console.log("\n== Amending");
if (afterSign?.status === "SIGNED") {
  await page.reload({ waitUntil: "networkidle" });
  await page.getByRole("tab", { name: /Consultation/ }).click();
  await page.getByRole("button", { name: "Amend", exact: true }).click();
  const row = page.getByRole("combobox", { name: "Diagnosis" }).first();
  await row.waitFor();
  check("each diagnosis is a search box showing its name", (await row.inputValue()) === "Acute bronchitis");
  await row.fill("hypertens");
  await page.getByRole("option", { name: /I10/ }).click();
  check("picking replaces it with the standard one", (await row.inputValue()) === "Hypertension");
  await page.screenshot({ path: `${shots}diagnoses-3-amend.png` });
} else {
  check("signing worked so the amend form could be checked", false, "consultation was not signed");
}

await page.setViewportSize({ width: 390, height: 844 });
check("no JavaScript errors", errors.length === 0, errors.join(" | "));
await browser.close();
summary();
