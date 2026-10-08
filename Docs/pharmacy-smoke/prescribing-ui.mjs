// Drives the doctor's prescription workspace in a real browser against the real backend: switch
// prescribing on, enter medicines with every direction, hit the stock limit and split it, add a
// medicine the pharmacy does not stock, edit a row, close and reopen the record (the draft is kept),
// then sign - and check what the pharmacist sees and what is printed.
import { readFileSync, mkdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { call, check, expectStatus, newKey, summary } from "./lib.mjs";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE ?? "playwright");
const { p1, adminToken } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const stamp = Date.now().toString().slice(-6);
const future = (days) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);
const WEB = process.env.WEB_BASE ?? "http://localhost:5174";
const shots = fileURLToPath(new URL("./screenshots/", import.meta.url));
mkdirSync(shots, { recursive: true });
const pharm = (method, path, opts = {}) => call(method, `/api/v1/pharmacy${path}`, { token: p1.token, ...opts });

// --- setup through the API: doctor, stock, a patient with an open consultation ---------------
const doctorSession = await call("POST", "/api/v1/auth/login", { body: { email: "d.mokoena@test.example", password: "ChangeMe123!" } });
expectStatus("doctor login (run prescribing.mjs once first to create the doctor)", doctorSession, 200);
const doctor = doctorSession.body.accessToken;
const pharmacyId = (await call("GET", "/api/v1/prescribing/medicines?q=zz", { token: doctor })).body.facilityId;
const facilities = await call("GET", "/api/v1/facilities", { token: adminToken });
const clinic = (facilities.body.items ?? facilities.body).find((f) => f.name === "Test Clinic");

const product = async (code, name, generic) => expectStatus(`product ${name}`, await pharm("POST", "/products", { body: { code: `${code}${stamp}`, displayName: `${name} ${stamp}`, genericName: `${generic}${stamp}`, category: "MEDICINE", baseUnit: "TABLET", packSize: 10, batchTracked: true, expiryTracked: true, facilityId: pharmacyId, reorderThreshold: 5, targetQuantity: 100 } }), 201).body;
const stock = async (productId, lot, qty) => expectStatus(`receive ${qty}`, await pharm("POST", "/receipts", { headers: { "Idempotency-Key": newKey() }, body: { facilityId: pharmacyId, invoiceNumber: `INV-${lot}-${stamp}`, lines: [{ productId, lotNumber: lot, expiryDate: future(300), expiryPrecision: "DAY", packs: qty / 10, packSizeUsed: 10, baseQuantity: qty }] } }), 201);
const cipro = await product("CIP", "Ciprofloxacin 500 mg", "Ciprofloxacin");
await product("PAN", "Panado", "Paracetamol");         // out of stock
const painease = await product("PEA", "Painease", "Paracetamol");   // the in-stock alternative
await stock(cipro.id, "CIP-1", 20);
await stock(painease.id, "PEA-1", 100);

function saIdNumber(seed) {
  const body = `900101${String(5000 + seed).padStart(4, "0")}08`;
  let sum = 0;
  [...body].reverse().forEach((digit, index) => { let v = Number(digit); if (index % 2 === 0) { v *= 2; if (v > 9) v -= 9; } sum += v; });
  return body + String((10 - (sum % 10)) % 10);
}
const patient = expectStatus("patient", await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: "Uma", lastName: `Browser${stamp}`, idNumber: saIdNumber(Number(stamp.slice(-4)) % 4000 + 50), address: "1 Test St", contactNumber: `08277${stamp}`.slice(0, 10) } }), 201);
const visit = expectStatus("visit", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId: patient.body.id, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201);
expectStatus("consultation draft", await call("POST", `/api/v1/visits/${visit.body.visit.id}/consultations`, { token: doctor, body: { vitalsBypassReason: "FOLLOW_UP_NO_CHANGE" } }), 201);

// --- the browser ------------------------------------------------------------------------------
const browser = await chromium.launch({ headless: true });
const context = await browser.newContext({ viewport: { width: 1280, height: 1000 }, acceptDownloads: true });
await context.addInitScript(([token]) => {
  sessionStorage.setItem("ulwembu.tenantToken", token);
  sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic");
}, [doctor]);
const page = await context.newPage();
const errors = [];
page.on("pageerror", (error) => errors.push(error.message));
page.on("console", (m) => { if (m.type() === "error" && !/Failed to load resource/.test(m.text())) errors.push(m.text()); });

const openConsultation = async () => {
  await page.goto(`${WEB}/app/patients/${patient.body.id}?visitId=${visit.body.visit.id}`, { waitUntil: "networkidle" });
  await page.getByRole("tab", { name: /Consultation/ }).click();
  await page.getByRole("heading", { name: "Prescription", exact: true }).waitFor();
};
const name = () => page.getByRole("combobox", { name: /Medicine name/ });
const fill = async (fields) => {
  if (fields.strength !== undefined) await page.getByLabel(/^Strength & form/).fill(fields.strength);
  if (fields.dose !== undefined) await page.getByLabel(/^Dose \*/).fill(fields.dose);
  if (fields.route !== undefined) await page.getByLabel(/^Route \*/).selectOption(fields.route);
  if (fields.frequency !== undefined) await page.getByLabel(/^Frequency \*/).fill(fields.frequency);
  if (fields.duration !== undefined) await page.getByLabel(/^Duration \*/).fill(fields.duration);
  if (fields.quantity !== undefined) await page.getByLabel(/^Quantity \*/).fill(String(fields.quantity));
  if (fields.unit !== undefined) await page.getByLabel(/^Quantity unit/).selectOption(fields.unit);
};
const rows = () => page.locator("table tbody tr");

console.log("\n== Prescribing starts switched off");
await openConsultation();
const prescribeSwitch = page.getByRole("switch", { name: /Prescribe for this visit/ });
check("the Prescription section is there, and prescribing is off by default", !(await prescribeSwitch.isChecked()) && (await page.getByText("No prescription for this visit").count()) === 1);
await page.screenshot({ path: `${shots}prescribing-0-off.png` });
await prescribeSwitch.check({ force: true });
await page.getByRole("heading", { name: /Add a medicine/ }).waitFor();
check("switching it on opens the form and an empty table", (await page.getByText("Your prescription starts here").count()) === 1);

console.log("\n== Search the pharmacy's stock, then hit the limit");
await name().fill("Cipro");
const cipOption = page.getByRole("listbox", { name: "Medicines" }).getByRole("option").filter({ hasText: "Ciprofloxacin" }).first();
await cipOption.waitFor();
check("the search shows the product and how many are on the shelf (20)", /20/.test(await cipOption.innerText()));
await page.screenshot({ path: `${shots}prescribing-1-search.png` });
await cipOption.click();
check("picking it fills the name and sets the supply to Pharmacy", (await name().inputValue()).includes("Ciprofloxacin") && (await page.getByLabel(/^Who supplies it/).inputValue()) === "PHARMACY");
await fill({ strength: "500 mg tablet", dose: "1 tablet", route: "Oral", frequency: "Twice daily", duration: "10 days", quantity: 35 });
await page.getByRole("button", { name: "Add to prescription" }).click();
await page.getByText(/The pharmacy holds 20, you asked for 35/).waitFor();
check("asking for 35 when 20 exist is refused with the figures", true);
await page.screenshot({ path: `${shots}prescribing-2-shortfall.png` });
await page.getByRole("button", { name: "Take 20 from the pharmacy, patient buys 15" }).click();
await page.waitForTimeout(300);
check("one click splits it: 20 from the pharmacy and 15 for the patient to buy", (await rows().count()) === 2 && /20/.test(await rows().nth(0).innerText()) && /15/.test(await rows().nth(1).innerText()) && /Patient buys/.test(await rows().nth(1).innerText()));

console.log("\n== An out-of-stock medicine offers an in-stock alternative");
await name().fill("Panado");
const panadoOption = page.getByRole("listbox", { name: "Medicines" }).getByRole("option").filter({ hasText: "Panado" }).first();
await panadoOption.waitFor();
check("it shows Out of stock and offers the same medicine in stock", /Out of stock/.test(await panadoOption.innerText()) && /Painease/.test(await panadoOption.innerText()));
await page.screenshot({ path: `${shots}prescribing-3-out-of-stock.png` });
await panadoOption.getByRole("button", { name: /Painease/ }).click();
check("choosing the alternative fills the form from it, with the pharmacy supplying", (await name().inputValue()).includes("Painease") && (await page.getByLabel(/^Who supplies it/).inputValue()) === "PHARMACY");
await fill({ strength: "500 mg tablet", dose: "2 tablets", route: "Oral", frequency: "Every 6 hours", duration: "3 days", quantity: 24 });
await page.getByRole("button", { name: "Add to prescription" }).click();
await page.waitForTimeout(300);
check("it is added as a pharmacy row", (await rows().count()) === 3);

console.log("\n== A medicine the pharmacy does not stock");
await name().fill("Vitamin C");
await page.getByRole("listbox", { name: "Medicines" }).getByText(/Not in the pharmacy/).waitFor();
check("it is not in the list, and the supply can only be Patient buys", (await page.getByLabel(/^Who supplies it/).inputValue()) === "BUY" && (await page.getByLabel(/^Who supplies it/).evaluate((select) => [...select.options].find((option) => option.value === "PHARMACY").disabled)));
await fill({ strength: "500 mg tablet", dose: "1 tablet", route: "Oral", frequency: "Once daily", duration: "30 days", quantity: 30, unit: "tablets" });
await page.getByLabel(/^Patient instructions/).fill("Over the counter");
await page.getByRole("button", { name: "Add to prescription" }).click();
await page.waitForTimeout(300);
check("it is added as a patient-buys row", (await rows().count()) === 4 && /Patient buys/.test(await rows().nth(3).innerText()));

console.log("\n== Duplicates are refused, rows can be edited and removed");
await name().fill("Vitamin C");
await fill({ strength: "500 mg tablet", dose: "1 tablet", route: "Oral", frequency: "Once daily", duration: "30 days", quantity: 10, unit: "tablets" });
await page.getByRole("button", { name: "Add to prescription" }).click();
await page.getByText(/already on this prescription/).waitFor();
check("the same medicine and strength twice is refused", (await rows().count()) === 4);
await page.getByRole("button", { name: "Clear entry" }).click();
await page.getByRole("button", { name: "Edit Vitamin C" }).click();
await page.getByRole("heading", { name: /Edit Vitamin C/ }).waitFor();
await page.getByLabel(/^Quantity \*/).fill("28");
await page.getByRole("button", { name: "Update medicine" }).click();
await page.waitForTimeout(300);
check("editing a row updates it in place (28)", (await rows().count()) === 4 && /28/.test(await rows().nth(3).innerText()));
await page.screenshot({ path: `${shots}prescribing-4-table.png`, fullPage: true });

console.log("\n== Close the record and come back: nothing is lost");
await page.waitForTimeout(2500);
check("the draft saved itself", (await page.getByText(/Draft saved at/).count()) === 1);
const savedOnServer = await call("GET", `/api/v1/visits/${visit.body.visit.id}/consultations/current`, { token: doctor });
check("the prescription is stored with the draft on the server", (savedOnServer.body.item?.prescriptionDraft ?? "").includes("Vitamin C"));
await openConsultation();
await page.getByRole("button", { name: "Edit Vitamin C" }).waitFor();
check("reopening shows prescribing on with all 4 medicines", (await prescribeSwitch.isChecked()) && (await rows().count()) === 4);

console.log("\n== Review, then sign");
await page.getByRole("button", { name: "Review prescription" }).click();
const dialog = page.getByRole("dialog");
await dialog.getByText("From the pharmacy").waitFor();
check("the review lists the pharmacy medicines and the ones to buy separately", (await dialog.getByText("For the patient to buy").count()) === 1 && /twice daily/.test(await dialog.innerText()));
await page.screenshot({ path: `${shots}prescribing-5-review.png` });
await dialog.getByRole("button", { name: "Back to editing" }).click();
await page.getByRole("button", { name: "Sign & choose next step" }).click();
const sendButton = page.getByRole("button", { name: "Send to pharmacy" });
check("Send to pharmacy is available now that there is a prescription", await sendButton.isEnabled());
await sendButton.click();
await page.waitForTimeout(3000);

console.log("\n== What the pharmacy and the record now hold");
const queue = (await call("GET", `/api/v1/prescriptions/queue?facilityId=${pharmacyId}`, { token: p1.token })).body.items;
const prescription = queue.find((p) => p.patientId === patient.body.id);
check("the prescription reached the pharmacy queue", !!prescription, JSON.stringify(queue.map((q) => q.patientName)));
const dispensed = prescription?.items ?? [];
check("2 lines for the pharmacist (Ciprofloxacin 20, Painease 24), matched to products", dispensed.length === 2 && dispensed.every((i) => i.mappingStatus === "CONFIRMED") && dispensed.find((i) => i.drugName.includes("Ciprofloxacin"))?.quantity === 20, JSON.stringify(dispensed.map((i) => [i.drugName, i.quantity])));
const cipLine = dispensed.find((i) => i.drugName.includes("Ciprofloxacin"));
check("each line keeps its directions as separate fields and as a sentence", cipLine?.directions?.route === "Oral" && cipLine.directions.frequency === "Twice daily" && cipLine.directions.duration === "10 days" && /twice daily/.test(cipLine.dosage), JSON.stringify(cipLine?.directions));
const buy = prescription?.purchaseItems ?? [];
check("2 buy lines (Ciprofloxacin rest 15, Vitamin C 28 with its instruction)", buy.length === 2 && buy.find((b) => b.drugName.includes("Ciprofloxacin"))?.quantity === 15 && buy.find((b) => b.drugName.startsWith("Vitamin"))?.quantity === 28 && buy.find((b) => b.drugName.startsWith("Vitamin"))?.directions?.instructions === "Over the counter", JSON.stringify(buy));

console.log("\n== The pharmacist's screen and the printout");
const pharmacist = await context.newPage();
await pharmacist.addInitScript(([token]) => { sessionStorage.setItem("ulwembu.tenantToken", token); sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic"); }, [p1.token]);
await pharmacist.setViewportSize({ width: 1280, height: 1000 });
await pharmacist.goto(`${WEB}/app/pharmacy?facilityId=${pharmacyId}`, { waitUntil: "networkidle" });
await pharmacist.getByText(prescription.serialNumber).first().waitFor({ timeout: 10000 });
check("the pharmacist sees the buy lines and has no way to choose a medicine", (await pharmacist.getByText(/The patient buys these/).count()) >= 1 && (await pharmacist.getByLabel("Search stock products").count()) === 0);
await pharmacist.screenshot({ path: `${shots}prescribing-6-pharmacist.png`, fullPage: true });

const printPage = await context.newPage();
await printPage.addInitScript(() => { window.print = () => {}; });
await printPage.goto(`${WEB}/print/prescription/${prescription.id}`, { waitUntil: "networkidle" });
await printPage.getByText("Prescribed medication").waitFor();
check("the printout lists the dispensed medicines with their directions", (await printPage.getByText(/Ciprofloxacin 500 mg/).count()) >= 1 && (await printPage.getByText(/twice daily/).count()) >= 1);
check("and a separate 'To buy at a pharmacy' section", (await printPage.getByText("To buy at a pharmacy").count()) === 1);
await printPage.screenshot({ path: `${shots}prescribing-7-print.png`, fullPage: true });

check("no JavaScript errors anywhere", errors.length === 0, errors.join(" | "));
await browser.close();
summary();
