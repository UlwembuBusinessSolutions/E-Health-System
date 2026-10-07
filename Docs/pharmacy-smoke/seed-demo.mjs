// Fills the dispensing queue with realistic demo prescriptions, written the way a doctor writes them
// (through the real consultation sign-off), so they carry matched products, live stock and buy lists.
// Needs the doctor from prescribing.mjs. Safe to run repeatedly: it adds more each time.
import { readFileSync } from "node:fs";
import { call, expectStatus, newKey, summary } from "./lib.mjs";

const { p1, adminToken } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const stamp = Date.now().toString().slice(-6);
const future = (days) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);
const pharm = (method, path, opts = {}) => call(method, `/api/v1/pharmacy${path}`, { token: p1.token, ...opts });

const doctorLogin = await call("POST", "/api/v1/auth/login", { body: { email: "d.mokoena@test.example", password: "ChangeMe123!" } });
expectStatus("doctor login (run prescribing.mjs once first to create the doctor)", doctorLogin, 200);
const doctor = doctorLogin.body.accessToken;
const pharmacyId = (await call("GET", "/api/v1/prescribing/medicines?q=zz", { token: doctor })).body.facilityId;
const clinic = ((await call("GET", "/api/v1/facilities", { token: adminToken })).body.items ?? []).find((f) => f.name === "Test Clinic");

// ---- stock ----------------------------------------------------------------------------------
const catalogue = [
  ["AMX", "Amoxicillin 500 mg capsules", "CAPSULE", 100, {}],
  ["PCM", "Paracetamol 500 mg tablets", "TABLET", 200, {}],
  ["MET", "Metformin 500 mg tablets", "TABLET", 150, {}],
  ["AML", "Amlodipine 5 mg tablets", "TABLET", 100, {}],
  ["IBU", "Ibuprofen 400 mg tablets", "TABLET", 120, {}],
  ["CET", "Cetirizine 10 mg tablets", "TABLET", 60, {}],
  ["OME", "Omeprazole 20 mg capsules", "CAPSULE", 60, {}],
  ["ALP", "Alprazolam 0.5 mg tablets", "TABLET", 60, { schedule: "S5" }],
  ["ATO", "Atorvastatin 20 mg tablets", "TABLET", 0, {}],
];
const products = {};
for (const [code, name, unit, qty, extra] of catalogue) {
  const made = expectStatus(`product ${name}`, await pharm("POST", "/products", { body: { code: `${code}-${stamp}`, displayName: name, genericName: name.split(" ")[0], category: "MEDICINE", baseUnit: unit, packSize: 10, batchTracked: true, expiryTracked: true, facilityId: pharmacyId, reorderThreshold: 20, targetQuantity: 200, ...extra } }), 201).body;
  products[code] = made;
  if (qty > 0) {
    expectStatus(`stock ${qty} ${name}`, await pharm("POST", "/receipts", { headers: { "Idempotency-Key": newKey() }, body: { facilityId: pharmacyId, invoiceNumber: `DEMO-${code}-${stamp}`, lines: [{ productId: made.id, lotNumber: `L${code}${stamp.slice(-3)}`, expiryDate: future(400), expiryPrecision: "DAY", packs: qty / 10, packSizeUsed: 10, baseQuantity: qty }] } }), 201);
  }
}

// ---- patients and prescriptions ---------------------------------------------------------------
function saIdNumber(seed, birth) {
  const body = `${birth}${String(5000 + (seed % 4000)).padStart(4, "0")}08`;
  let sum = 0;
  [...body].reverse().forEach((digit, index) => { let v = Number(digit); if (index % 2 === 0) { v *= 2; if (v > 9) v -= 9; } sum += v; });
  return body + String((10 - (sum % 10)) % 10);
}
const stock = (code, quantity, dosage) => ({ drugName: products[code].displayName, dosage, quantity, productId: products[code].id });

const prescriptions = [
  { first: "Thandi", last: "Nkosi", birth: "880312", items: [stock("AMX", 21, "1 three times daily for 7 days"), stock("PCM", 20, "2 tablets every 6 hours as needed for pain")] },
  { first: "Sipho", last: "Dlamini", birth: "620925", items: [stock("MET", 60, "1 twice daily with meals"), stock("AML", 30, "1 daily in the morning")] },
  { first: "Lerato", last: "Mokoena", birth: "950718", items: [stock("IBU", 30, "1 three times daily after food")],
    buy: [{ drugName: "Vitamin C 500 mg", dosage: "1 daily", quantity: 30, note: "Over the counter" }] },
  { first: "Pieter", last: "van der Merwe", birth: "740201", items: [stock("ALP", 30, "1 at night when needed, short course only")] },
  { first: "Zanele", last: "Khumalo", birth: "010630", items: [stock("CET", 14, "1 at night"), stock("OME", 28, "1 daily before breakfast")] },
  { first: "Ayanda", last: "Zulu", birth: "791104", items: [stock("AML", 30, "1 daily")],
    buy: [{ drugName: products.ATO.displayName, dosage: "1 at night", quantity: 30, productId: products.ATO.id, note: "Out of stock here" }] },
  { first: "Johan", last: "Botha", birth: "580813", items: [stock("PCM", 30, "1 to 2 tablets every 6 hours"), stock("IBU", 20, "1 twice daily after food")] },
  { first: "Naledi", last: "Sithole", birth: "991222", items: [stock("AMX", 15, "1 three times daily for 5 days")] },
];

let seed = Number(stamp.slice(-4)) % 3000;
for (const rx of prescriptions) {
  seed += 7;
  const patient = expectStatus(`patient ${rx.first} ${rx.last}`, await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: rx.first, lastName: rx.last, idNumber: saIdNumber(seed, rx.birth), address: "12 Protea Street, Soweto", contactNumber: `0${["82", "83", "84", "72", "76"][seed % 5]}${String(Date.now()).slice(-7)}` } }), 201);
  const visit = expectStatus("visit", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId: patient.body.id, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201);
  const consultation = expectStatus("consultation", await call("POST", `/api/v1/visits/${visit.body.visit.id}/consultations`, { token: doctor, body: { vitalsBypassReason: "FOLLOW_UP_NO_CHANGE" } }), 201);
  expectStatus(`prescribe for ${rx.first} ${rx.last}`, await call("POST", `/api/v1/consultations/${consultation.body.id}/sign`, { token: doctor, body: { outcome: "SEND_TO_PHARMACY", pharmacyItems: rx.items, purchaseItems: rx.buy ?? [] } }), 200);
}

const queue = (await call("GET", `/api/v1/prescriptions/queue?facilityId=${pharmacyId}`, { token: p1.token })).body.items;
console.log(`\nThe dispensing queue now holds ${queue.length} prescriptions.`);
summary();
