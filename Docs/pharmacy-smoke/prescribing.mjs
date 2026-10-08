// Prescribing acceptance checks against the real running API: a doctor searches the pharmacy's
// stock, prescribes only what is on the shelf, adds medicines for the patient to buy when
// something is out, and the pharmacy screens and the prescription record stay in step.
import { readFileSync } from "node:fs";
import { call, check, expectStatus, newKey, summary } from "./lib.mjs";

const { facilityId: mainPharmacyId, p1, adminToken } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const stamp = Date.now().toString().slice(-6);
const future = (days) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);
const pharm = (method, path, opts = {}) => call(method, `/api/v1/pharmacy${path}`, { token: p1.token, ...opts });

console.log("\n== Setup: a clinic, a licensed doctor, products on and off the shelf");
const facilities = await call("GET", "/api/v1/facilities", { token: adminToken });
let clinic = (facilities.body.items ?? facilities.body).find((f) => f.name === "Test Clinic");
if (!clinic) clinic = expectStatus("clinic created", await call("POST", "/api/v1/facilities", { token: adminToken, body: { name: "Test Clinic", code: "CLIN1", type: "CLINIC" } }), 201).body;
const roles = await call("GET", "/api/v1/roles", { token: adminToken });
const doctorRoleId = (roles.body.items ?? roles.body).find((r) => r.name === "Doctor")?.id;
check("Doctor role found", !!doctorRoleId);
let doctorSession = await call("POST", "/api/v1/auth/login", { body: { email: "d.mokoena@test.example", password: "ChangeMe123!" } });
if (doctorSession.status !== 200) {
  expectStatus("doctor created", await call("POST", "/api/v1/admin/staff", { token: adminToken, body: { firstName: "Dee", lastName: "Mokoena", employeeNumber: "EMP-D1", email: "d.mokoena@test.example", contactNumber: "0821110001", gender: "FEMALE", facilityId: clinic.id, roleId: doctorRoleId, hpcsaNumber: "MP0123456", hpcsaExpiryDate: "2030-01-01", temporaryPassword: "ChangeMe123!" } }), 201);
  doctorSession = await call("POST", "/api/v1/auth/login", { body: { email: "d.mokoena@test.example", password: "ChangeMe123!" } });
}
expectStatus("doctor login", doctorSession, 200);
const doctor = doctorSession.body.accessToken;
const rx = (method, path, opts = {}) => call(method, path, { token: doctor, ...opts });

// Signing "send to pharmacy" always goes to the organisation's pharmacy, so find out which one that is.
const pharmacyId = (await call("GET", "/api/v1/prescribing/medicines?q=zz", { token: doctor })).body.facilityId;
check("the doctor can see which pharmacy prescriptions go to", !!pharmacyId);
const product = async (code, name, extra = {}) => expectStatus(`product ${name}`, await pharm("POST", "/products", { body: { code: `${code}${stamp}`, displayName: `${name} ${stamp}`, category: "MEDICINE", baseUnit: "TABLET", packSize: 10, batchTracked: true, expiryTracked: true, facilityId: pharmacyId, reorderThreshold: 30, targetQuantity: 300, ...extra } }), 201).body;
const stock = async (productId, lot, qty, days = 300) => expectStatus(`receive ${qty}`, await pharm("POST", "/receipts", { headers: { "Idempotency-Key": newKey() }, body: { facilityId: pharmacyId, invoiceNumber: `INV-${lot}-${stamp}`, lines: [{ productId, lotNumber: lot, expiryDate: future(days), expiryPrecision: "DAY", packs: qty / 10, packSizeUsed: 10, baseQuantity: qty }] } }), 201);
const amox = await product("AMX", "Amoxicillin 500 mg", { genericName: `Amoxicillin${stamp}` });
const ibu = await product("IBU", "Ibuprofen 400 mg", { genericName: `Ibuprofen${stamp}` });
const brandA = await product("PNA", "Panado", { genericName: `Paracetamol${stamp}` });      // out of stock
const brandB = await product("PNB", "Painease", { genericName: `Paracetamol${stamp}` });    // in stock: an alternative
const lowStock = await product("LOW", "Loratadine 10 mg", { genericName: `Loratadine${stamp}` });
await stock(amox.id, "AMX-1", 20);
await stock(ibu.id, "IBU-1", 100);
await stock(brandB.id, "PNB-1", 200);
await stock(lowStock.id, "LOW-1", 10);

// A South African ID number: birth date, sequence, citizenship, filler, then a Luhn check digit.
function saIdNumber(seed) {
  const body = `900101${String(5000 + seed).padStart(4, "0")}08`;
  let sum = 0;
  [...body].reverse().forEach((digit, index) => {
    let value = Number(digit);
    if (index % 2 === 0) { value *= 2; if (value > 9) value -= 9; }
    sum += value;
  });
  return body + String((10 - (sum % 10)) % 10);
}
let patientCounter = 0;
async function readyVisit() {
  patientCounter += 1;
  const idNumber = saIdNumber((Number(stamp.slice(-4)) % 4000) + patientCounter);
  const patient = expectStatus("patient registered", await call("POST", "/api/v1/patients", { token: adminToken, body: { firstName: "Pat", lastName: `Rx${patientCounter}`, idNumber, address: "1 Test St", contactNumber: `08299${String(Date.now()).slice(-5)}${patientCounter}`.slice(0, 10) } }), 201);
  const visit = expectStatus("visit opened", await call("POST", "/api/v1/visits", { token: adminToken, body: { patientId: patient.body.id, facilityId: clinic.id, visitType: "NEW", serviceStream: "GENERAL" } }), 201);
  const visitId = visit.body.visit?.id ?? visit.body.visitId ?? visit.body.id;
  const consultation = expectStatus("consultation draft", await rx("POST", `/api/v1/visits/${visitId}/consultations`, { body: { vitalsBypassReason: "FOLLOW_UP_NO_CHANGE" } }), 201);
  return { visitId, consultationId: consultation.body.id, patientId: patient.body.id };
}
const sign = (consultationId, body) => rx("POST", `/api/v1/consultations/${consultationId}/sign`, { body: { outcome: "SEND_TO_PHARMACY", ...body } });
const queue = async () => (await call("GET", `/api/v1/prescriptions/queue?facilityId=${pharmacyId}`, { token: p1.token })).body.items;

console.log("\n== The doctor searches the pharmacy's stock");
const med = async (q) => (await rx("GET", `/api/v1/prescribing/medicines?q=${encodeURIComponent(q)}`)).body;
const amoxResult = (await med(`Amoxicillin 500 mg ${stamp}`)).medicines?.[0];
check("search finds the product with how much can be handed over today (20, at its reorder level so LOW)", amoxResult?.available === 20 && amoxResult.level === "LOW", JSON.stringify(amoxResult));
check("it carries the pharmacy it is searching", !!(await med(`Amoxicillin ${stamp}`)).facilityName);
const lowResult = (await med(`Loratadine 10 mg ${stamp}`)).medicines?.[0];
check("a product at or under its reorder level is marked LOW", lowResult?.level === "LOW" && lowResult.available === 10, JSON.stringify(lowResult));
const outResult = (await med(`Panado ${stamp}`)).medicines?.[0];
check("an out-of-stock product is marked OUT", outResult?.level === "OUT" && outResult.available === 0, JSON.stringify(outResult));
check("and it suggests the in-stock product with the same generic name", outResult?.alternatives?.length === 1 && outResult.alternatives[0].name.includes("Painease") && outResult.alternatives[0].available === 200, JSON.stringify(outResult?.alternatives));
check("a one-letter search returns nothing (no scanning the whole shelf)", (await med("a")).medicines.length === 0);
const expiredTest = await pharm("POST", "/receipts", { headers: { "Idempotency-Key": newKey() }, body: { facilityId: pharmacyId, invoiceNumber: `INV-X-${stamp}`, lines: [{ productId: lowStock.id, lotNumber: "LOW-2", expiryDate: future(5), expiryPrecision: "DAY", packs: 1, packSizeUsed: 10, baseQuantity: 10 }] } });
check("(setup) a short-dated lot is accepted", expiredTest.status === 201);
const afterShort = (await med(`Loratadine 10 mg ${stamp}`)).medicines?.[0];
check("nearest expiry is shown so the doctor sees short-dated stock", afterShort.available === 20 && afterShort.nearestExpiry === future(5), JSON.stringify(afterShort));

console.log("\n== Prescribing more than the shelf holds is refused");
const v1 = await readyVisit();
const tooMuch = await sign(v1.consultationId, { pharmacyItems: [{ drugName: `Amoxicillin 500 mg ${stamp}`, dosage: "1 three times daily", quantity: 60, productId: amox.id }] });
check("asking for 60 when 20 exist is refused (422) with a plain reason", tooMuch.status === 422 && /Only 20 of Amoxicillin/.test(tooMuch.body.message ?? ""), `(got ${tooMuch.status}: ${JSON.stringify(tooMuch.body)})`);
const twoLines = await sign(v1.consultationId, { pharmacyItems: [
  { drugName: "Amox a", dosage: "x", quantity: 15, productId: amox.id }, { drugName: "Amox b", dosage: "x", quantity: 15, productId: amox.id }] });
check("two lines for the same product are added together (15 + 15 > 20)", twoLines.status === 422, `(got ${twoLines.status})`);
const outLine = await sign(v1.consultationId, { pharmacyItems: [{ drugName: "Panado", dosage: "x", quantity: 1, productId: brandA.id }] });
check("an out-of-stock product cannot be prescribed for dispensing", outLine.status === 422 && /out of stock/.test(outLine.body.message ?? ""), JSON.stringify(outLine.body));
const draft = await rx("GET", `/api/v1/visits/${v1.visitId}/consultations/current`);
check("the refusals left the consultation unsigned and created nothing", draft.body.item?.status === "DRAFT" && (await queue()).every((p) => p.patientId !== v1.patientId));

console.log("\n== Out of stock: the patient buys it instead");
const inStockPurchase = await sign(v1.consultationId, { purchaseItems: [{ drugName: "Amoxicillin", dosage: "x", quantity: 5, productId: amox.id }] });
check("a medicine the pharmacy can cover cannot be put on the buy list", inStockPurchase.status === 422 && /is in stock/.test(inStockPurchase.body.message ?? ""), JSON.stringify(inStockPurchase.body));

const signed = await sign(v1.consultationId, {
  pharmacyItems: [{ drugName: `Amoxicillin 500 mg ${stamp}`, dosage: "1 three times daily", quantity: 20, productId: amox.id }],
  purchaseItems: [
    { drugName: `Panado ${stamp}`, dosage: "2 tablets 6 hourly", quantity: 30, productId: brandA.id },
    { drugName: "Vitamin C 500 mg", dosage: "1 daily", quantity: 30, note: "Over the counter" },
  ] });
expectStatus("sign with 1 dispensed medicine and 2 for the patient to buy", signed, 200);
const rxFor = async () => (await queue()).find((p) => p.patientId === v1.patientId);
let prescription = await rxFor();
check("the pharmacy queue shows the prescription", !!prescription, JSON.stringify((await queue()).map((p) => p.serialNumber)));
const amoxItem = prescription.items[0];
check("the dispensed line arrives already matched to the product (no mapping step)", prescription.items.length === 1 && amoxItem.mappingStatus === "CONFIRMED" && amoxItem.productId === amox.id, JSON.stringify(amoxItem));
check("with the live stock and the lot to take", amoxItem.availableQuantity === 20 && amoxItem.suggestedLot?.lot === "AMX-1", JSON.stringify(amoxItem.suggestedLot));
const purchases = prescription.purchaseItems;
check("the two buy lines are on the prescription", purchases.length === 2, JSON.stringify(purchases));
const panado = purchases.find((p) => p.drugName.startsWith("Panado"));
const vitamin = purchases.find((p) => p.drugName.startsWith("Vitamin"));
check("the picked-but-out product is recorded as OUT_OF_STOCK, the typed one as NOT_STOCKED", panado?.reason === "OUT_OF_STOCK" && panado.productName?.includes("Panado") && vitamin?.reason === "NOT_STOCKED" && vitamin.note === "Over the counter", JSON.stringify(purchases));

console.log("\n== The pharmacist dispenses; the buy lines never get in the way");
const dispensed = expectStatus("dispense the 20", await call("POST", `/api/v1/prescriptions/${prescription.id}/items/${amoxItem.id}/dispense`, { token: p1.token, body: {} }), 200);
check("the item is dispensed and the shelf is empty", dispensed.body.status === "DISPENSED" && (await pharm("GET", `/stock?facilityId=${pharmacyId}&q=AMX${stamp}`)).body.items.find((r) => r.productId === amox.id)?.available === 0);
const finished = await call("GET", `/api/v1/prescriptions/${prescription.id}`, { token: p1.token });
check("the prescription is DISPENSED even though the patient still has to buy two things", finished.body.status === "DISPENSED" && finished.body.purchaseItems.length === 2, finished.body.status);
check("it has left the dispensing queue", !(await rxFor()));
check("and the buy lines are still on the record for the printout", finished.body.purchaseItems.every((p) => p.reason));

console.log("\n== Partly covered: the rest goes on the buy list");
const v2 = await readyVisit();
expectStatus("sign: 20 Loratadine from the shelf and 40 more for the patient to buy", await sign(v2.consultationId, {
  pharmacyItems: [{ drugName: "Loratadine", dosage: "1 daily", quantity: 20, productId: lowStock.id }],
  purchaseItems: [{ drugName: "Loratadine", dosage: "1 daily", quantity: 40, productId: lowStock.id }] }), 200);
const partlyCovered = (await queue()).find((p) => p.patientId === v2.patientId);
check("the remainder is recorded as SHORT_STOCK", partlyCovered?.purchaseItems?.[0]?.reason === "SHORT_STOCK" && partlyCovered.purchaseItems[0].quantity === 40, JSON.stringify(partlyCovered?.purchaseItems));

// The split the screen offers: take what the shelf has, buy the rest. The units taken
// by the pharmacy lines must not count as still available for the patient to buy.
const v2b = await readyVisit();
expectStatus("sign: take 10 Ibuprofen from the shelf, have the patient buy 95 more", await sign(v2b.consultationId, {
  pharmacyItems: [{ drugName: "Ibuprofen", dosage: "1 daily", quantity: 10, productId: ibu.id }],
  purchaseItems: [{ drugName: "Ibuprofen rest", dosage: "1 daily", quantity: 95, productId: ibu.id }] }), 200);
const splitCase = (await queue()).find((p) => p.patientId === v2b.patientId);
check("the remainder of a split is accepted and recorded as SHORT_STOCK", splitCase?.purchaseItems?.[0]?.reason === "SHORT_STOCK", JSON.stringify(splitCase?.purchaseItems));
const v2c = await readyVisit();
const wholeCovered = await sign(v2c.consultationId, {
  pharmacyItems: [{ drugName: "Ibuprofen", dosage: "x", quantity: 10, productId: ibu.id }],
  purchaseItems: [{ drugName: "Ibuprofen", dosage: "x", quantity: 10, productId: ibu.id }] });
check("but a buy line the shelf could still cover after the dispensed lines is refused", wholeCovered.status === 422 && /is in stock/.test(wholeCovered.body.message ?? ""), `(got ${wholeCovered.status}: ${JSON.stringify(wholeCovered.body)})`);

console.log("\n== Only things to buy");
const v4 = await readyVisit();
const onlyBuy = expectStatus("sign with nothing to dispense", await sign(v4.consultationId, { purchaseItems: [{ drugName: "Panado", dosage: "x", quantity: 10, productId: brandA.id }] }), 200);
check("the pharmacy queue has nothing to dispense for it", !(await queue()).some((p) => p.patientId === v4.patientId));
const search = await call("GET", `/api/v1/patients/${v4.patientId}/prescriptions`, { token: p1.token });
check("but the prescription exists and is complete (it prints)", search.status === 200 && JSON.stringify(search.body).includes("Panado") , JSON.stringify(search.body).slice(0, 300));

console.log("\n== Nothing at all");
const v5 = await readyVisit();
const nothing = await sign(v5.consultationId, { pharmacyItems: [], purchaseItems: [] });
check("sending to pharmacy with no medicine is refused (400/422)", nothing.status === 400 || nothing.status === 422, `(got ${nothing.status})`);

console.log("\n== Typed-name lines still work");
const v6 = await readyVisit();
const typed = expectStatus("sign with a typed medicine (no product picked)", await sign(v6.consultationId, { pharmacyItems: [{ drugName: "Some old name", dosage: "x", quantity: 3 }] }), 200);
const typedRx = (await queue()).find((p) => p.patientId === v6.patientId);
check("it reaches the pharmacist unmatched", typedRx?.items[0].mappingStatus === "UNMAPPED", JSON.stringify(typedRx?.items?.[0]?.mappingStatus));
const typedDispense = await call("POST", `/api/v1/prescriptions/${typedRx.id}/items/${typedRx.items[0].id}/dispense`, { token: p1.token, body: {} });
check("and the pharmacist cannot dispense it: only the prescriber chooses the medicine (422, names the prescriber)", typedDispense.status === 422 && /prescriber/i.test(typedDispense.body.message ?? ""), `(got ${typedDispense.status}: ${JSON.stringify(typedDispense.body)})`);

console.log("\n== Structured directions are kept and shown");
const v7 = await readyVisit();
const directions = { strengthForm: "250 mg tablet", dose: "1 tablet", route: "Oral", frequency: "Once daily", duration: "3 days", quantityUnit: "tablets", instructions: "Take with food" };
expectStatus("sign with structured directions", await sign(v7.consultationId, {
  pharmacyItems: [{ drugName: `Ibuprofen 400 mg ${stamp}`, dosage: "1 tablet, oral, once daily, for 3 days. Take with food", quantity: 6, productId: ibu.id, directions }],
  purchaseItems: [{ drugName: "Lozenges", dosage: "1 every 3 hours", quantity: 24, directions: { strengthForm: "lozenge", dose: "1 lozenge", route: "Oral", frequency: "Every 3 hours", duration: "2 days", quantityUnit: "units" } }] }), 200);
const rx7 = (await queue()).find((p) => p.patientId === v7.patientId);
check("the pharmacist sees the directions as separate fields", rx7?.items[0].directions?.route === "Oral" && rx7.items[0].directions.duration === "3 days" && rx7.items[0].directions.instructions === "Take with food", JSON.stringify(rx7?.items[0].directions));
check("and the readable sentence", /once daily/.test(rx7?.items[0].dosage ?? ""));
check("buy lines keep their directions too", rx7?.purchaseItems[0].directions?.frequency === "Every 3 hours");
const tooLong = await sign((await readyVisit()).consultationId, { pharmacyItems: [{ drugName: "x", dosage: "y".repeat(301), quantity: 1 }] });
check("a sentence over 300 characters is refused (400)", tooLong.status === 400, `(got ${tooLong.status})`);

console.log("\n== The unsigned prescription is saved with the draft");
const v8 = await readyVisit();
const draftJson = JSON.stringify({ prescribe: true, entries: [{ key: "k1", name: "Ibuprofen", strengthForm: "400 mg tablet", dose: "1 tablet", quantity: 10 }] });
const saved = await rx("PATCH", `/api/v1/consultations/${v8.consultationId}`, { body: { allergyStatus: "UNKNOWN", prescriptionDraft: draftJson } });
check("the draft prescription is stored", saved.status === 200 && saved.body.prescriptionDraft === draftJson, `(got ${saved.status})`);
const reopened = await rx("GET", `/api/v1/visits/${v8.visitId}/consultations/current`);
check("reopening the record returns it", reopened.body.item?.prescriptionDraft === draftJson);
const notesOnly = await rx("PATCH", `/api/v1/consultations/${v8.consultationId}`, { body: { allergyStatus: "UNKNOWN", examinationNotes: "Chest clear" } });
check("saving only notes leaves the saved prescription untouched", notesOnly.body.prescriptionDraft === draftJson);
const cleared = await rx("PATCH", `/api/v1/consultations/${v8.consultationId}`, { body: { allergyStatus: "UNKNOWN", prescriptionDraft: "" } });
check("an empty draft clears it", cleared.body.prescriptionDraft === null);

summary();
