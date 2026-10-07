// Drives the doctor's prescribing screen in a real browser against the real backend:
// search the pharmacy's stock, add a medicine, hit the stock limit, split the rest onto the
// "patient buys" list, add an out-of-stock medicine and a typed one, sign - then check what the
// pharmacist sees, what the prescription record holds, and the printable prescription.
import { readFileSync, mkdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { call, check, expectStatus, newKey, summary } from "./lib.mjs";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE ?? "playwright");
const { facilityId: mainPharmacyId, p1, adminToken } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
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
const stock = async (productId, lot, qty) => expectStatus(`receive ${qty}`, await pharm("POST", "/receipts", { headers: { "Idempotency-Key": newKey() }, body: { facilityId: pharmacyId, invoiceNumber: `INV-${lot}-${stamp}`, lines: [{ productId: productId, lotNumber: lot, expiryDate: future(300), expiryPrecision: "DAY", packs: qty / 10, packSizeUsed: 10, baseQuantity: qty }] } }), 201);
const cipro = await product("CIP", "Ciprofloxacin 500 mg", "Ciprofloxacin");
const panado = await product("PAN", "Panado", "Paracetamol");       // out of stock
const painease = await product("PEA", "Painease", "Paracetamol");    // the in-stock alternative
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

console.log("\n== Open the consultation and choose Send to pharmacy");
await page.goto(`${WEB}/app/patients/${patient.body.id}?visitId=${visit.body.visit.id}`, { waitUntil: "networkidle" });
await page.getByRole("tab", { name: /Consultation/ }).click();
await page.getByRole("button", { name: "Sign & choose next step" }).click();
await page.getByRole("button", { name: "Send to pharmacy" }).click();
await page.getByLabel("Search the pharmacy's medicines").waitFor();
check("the prescribing workspace opens with the stock search", true);
check("the confirm button is disabled until something is prescribed", await page.getByRole("button", { name: "Confirm & send to pharmacy" }).isDisabled());

console.log("\n== Search shows what the shelf really holds");
const search = page.getByLabel("Search the pharmacy's medicines");
await search.fill("Cipro");
const option = page.getByRole("listbox", { name: "Medicines" }).getByRole("option").filter({ hasText: "Ciprofloxacin" }).first();
await option.waitFor();
check("the result shows the product with its stock (20 on the shelf)", /Ciprofloxacin/.test(await option.innerText()) && /20/.test(await option.innerText()), await option.innerText());
await page.screenshot({ path: `${shots}prescribing-1-search.png` });
await option.getByRole("button", { name: /Prescribe/ }).click();
await page.getByRole("heading", { name: "From the pharmacy" }).waitFor();

console.log("\n== The quantity can never exceed the shelf; the rest goes on the buy list");
const quantity = page.getByLabel(/^Quantity of Ciprofloxacin((?!to buy).)*$/).last();
await quantity.fill("35");
await page.getByText(/The pharmacy holds 20, you asked for 35/).waitFor();
check("asking for 35 shows the shortfall", true);
check("the confirm button stays disabled while the quantity is too high", await page.getByRole("button", { name: "Confirm & send to pharmacy" }).isDisabled());
await page.screenshot({ path: `${shots}prescribing-2-shortfall.png` });
await page.getByRole("button", { name: "Take 20, patient buys 15" }).click();
check("one click takes 20 from the pharmacy and puts 15 on the buy list", (await quantity.inputValue()) === "20" && (await page.getByRole("heading", { name: "For the patient to buy" }).count()) === 1 && (await page.getByLabel(/^Quantity of Ciprofloxacin.* to buy/).last().inputValue()) === "15");
await page.getByLabel("How it is taken").first().fill("1 twice daily");
await page.getByRole("button", { name: "1 twice daily" }).nth(1).click().catch(() => {});

console.log("\n== An out-of-stock medicine offers an in-stock alternative");
await search.fill("Panado");
const panadoOption = page.getByRole("listbox", { name: "Medicines" }).getByRole("option").filter({ hasText: "Panado" }).first();
await panadoOption.waitFor();
check("it is marked out of stock", /Out of stock/.test(await panadoOption.innerText()));
check("and the same medicine in stock is offered", /Painease/.test(await panadoOption.innerText()), await panadoOption.innerText());
await page.screenshot({ path: `${shots}prescribing-3-out-of-stock.png` });
await panadoOption.getByRole("button", { name: /Painease/ }).click();
check("choosing the alternative adds it to the pharmacy list", (await page.getByText(/Painease/).count()) >= 1);

console.log("\n== A typed medicine goes on the buy list");
await search.fill("Vitamin C 500 mg");
await page.getByRole("button", { name: /for the patient to buy/ }).click();
check("it appears as a buy line the doctor can name and dose", (await page.getByLabel("Medicine", { exact: true }).count()) >= 1);

console.log("\n== Fill the directions, then sign");
for (const field of await page.getByLabel("How it is taken").all()) {
  if (!(await field.inputValue())) await field.fill("1 daily");
}
await page.screenshot({ path: `${shots}prescribing-4-ready.png`, fullPage: true });
const confirm = page.getByRole("button", { name: "Confirm & send to pharmacy" });
check("the confirm button is now enabled", await confirm.isEnabled());
await confirm.click();
await page.waitForTimeout(3000);
await page.screenshot({ path: `${shots}prescribing-4b-after-confirm.png`, fullPage: true });

console.log("\n== What the pharmacy and the record now hold");
const queue = (await call("GET", `/api/v1/prescriptions/queue?facilityId=${pharmacyId}`, { token: p1.token })).body.items;
const prescription = queue.find((p) => p.patientId === patient.body.id);
check("the prescription reached the pharmacy queue", !!prescription, JSON.stringify(queue.map((q) => q.patientName)));
const dispensedLines = prescription?.items ?? [];
check("2 lines are for the pharmacist to dispense (Ciprofloxacin 20, Painease), already matched to products", dispensedLines.length === 2 && dispensedLines.every((i) => i.mappingStatus === "CONFIRMED") && dispensedLines.find((i) => i.drugName.includes("Ciprofloxacin"))?.quantity === 20, JSON.stringify(dispensedLines.map((i) => [i.drugName, i.quantity, i.mappingStatus])));
const buy = prescription?.purchaseItems ?? [];
check("2 lines are for the patient to buy (Ciprofloxacin rest, Vitamin C)", buy.length === 2 && buy.find((b) => b.drugName.includes("Ciprofloxacin"))?.quantity === 15 && buy.find((b) => b.drugName.startsWith("Vitamin"))?.reason === "NOT_STOCKED", JSON.stringify(buy));

console.log("\n== The pharmacist's screen shows both");
const pharmacist = await context.newPage();
await pharmacist.addInitScript(([token]) => { sessionStorage.setItem("ulwembu.tenantToken", token); sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic"); }, [p1.token]);
await pharmacist.setViewportSize({ width: 1280, height: 1000 });
await pharmacist.goto(`${WEB}/app/pharmacy?facilityId=${pharmacyId}`, { waitUntil: "networkidle" });
await pharmacist.getByText(prescription.serialNumber).first().waitFor({ timeout: 10000 });
check("the pharmacist sees the 'patient buys these' section", (await pharmacist.getByText(/The patient buys these/).count()) >= 1);
check("with the buy lines listed", (await pharmacist.getByText("Vitamin C 500 mg").count()) >= 1);
check("the pharmacist's screen has no way to choose a medicine", (await pharmacist.getByLabel("Search stock products").count()) === 0 && (await pharmacist.getByText(/Choose the stock product/).count()) === 0);
const legacyNote = pharmacist.getByText(/The prescriber did not choose a stock medicine for this line/).first();
if (await legacyNote.count()) check("a legacy free-text line explains it must go back to the prescriber", await legacyNote.isVisible());
await pharmacist.screenshot({ path: `${shots}prescribing-5-pharmacist.png`, fullPage: true });

console.log("\n== The printable prescription");
const printPage = await context.newPage();
await printPage.addInitScript(() => { window.print = () => {}; });
await printPage.goto(`${WEB}/print/prescription/${prescription.id}`, { waitUntil: "networkidle" });
await printPage.getByText("Prescribed medication").waitFor();
check("the printout lists the dispensed medicines", (await printPage.getByText(/Ciprofloxacin 500 mg/).count()) >= 1);
check("and a separate 'To buy at a pharmacy' section with the reasons", (await printPage.getByText("To buy at a pharmacy").count()) === 1 && (await printPage.getByText(/Not stocked by the clinic pharmacy/).count()) === 1 && (await printPage.getByText(/Rest of the quantity/).count()) === 1);
await printPage.screenshot({ path: `${shots}prescribing-6-print.png`, fullPage: true });

console.log("\n== Dispense from the pharmacist's screen, then reprint");
const item = dispensedLines.find((i) => i.drugName.includes("Ciprofloxacin"));
expectStatus("dispense Ciprofloxacin", await call("POST", `/api/v1/prescriptions/${prescription.id}/items/${item.id}/dispense`, { token: p1.token, body: {} }), 200);
await printPage.reload({ waitUntil: "networkidle" });
await printPage.getByText("Prescribed medication").waitFor();
check("the printout now shows what was dispensed", (await printPage.getByText("Dispensed 20").count()) >= 1);

check("no JavaScript errors anywhere", errors.length === 0, errors.join(" | "));
await browser.close();
summary();
