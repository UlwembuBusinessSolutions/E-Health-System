// Dispensing acceptance checks against the real running API: prescriber-chosen products, FEFO, expired lots,
// partial dispensing, collection, returns, Schedule 6 witness rule, patient-linked history.
import { readFileSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { call, check, expectStatus, newKey, summary } from "./lib.mjs";

const { facilityId, p1, p2 } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const token = p1.token;
const api = (method, path, opts = {}) => call(method, `/api/v1/pharmacy${path}`, { token, ...opts });
const rx = (method, path, opts = {}) => call(method, `/api/v1/prescriptions${path}`, { token, ...opts });
const stamp = Date.now().toString().slice(-6);
const future = (days) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);

const PSQL = process.env.PSQL ?? "psql";
const sql = (statement) => execFileSync(PSQL, ["-h", "localhost", "-p", process.env.PGPORT ?? "5543", "-U", "ulwembu", "-d", "ulwembu", "-At", "-c", statement],
  { env: { ...process.env, PGPASSWORD: "ulwembu_dev_local" } }).toString().split(/\r?\n/)[0].trim();

async function product(code, name, extra = {}) {
  const res = await api("POST", "/products", { body: { code: `${code}-${stamp}`, displayName: name, category: "MEDICINE", baseUnit: "TABLET",
    packSize: 10, batchTracked: true, expiryTracked: true, facilityId, reorderThreshold: 10, targetQuantity: 200, ...extra } });
  expectStatus(`create ${name}`, res, 201);
  return res.body;
}
async function receive(productId, lot, qty, days) {
  const res = await api("POST", "/receipts", { headers: { "Idempotency-Key": newKey() }, body: { facilityId, invoiceNumber: `INV-${lot}-${stamp}`,
    lines: [{ productId, lotNumber: lot, expiryDate: future(days), expiryPrecision: "DAY", packs: qty / 10, packSizeUsed: 10, baseQuantity: qty }] } });
  expectStatus(`receive ${qty} in ${lot}`, res, 201);
}
const available = async (productId) => {
  const s = await api("GET", `/stock?facilityId=${facilityId}&q=${stamp}`);
  return s.body.items.find((r) => r.productId === productId)?.available;
};

// A patient, a visit and a pending prescription — seeded directly because registering a patient and
// getting a doctor to prescribe would need several more roles; the dispensing endpoints are the real ones.
function seedPrescription(serial, items) {
  const patientId = sql(`insert into demo_clinic.patients (mpi_number, first_name, last_name, date_of_birth, gender, citizenship_status, id_number, address, contact_number)
    values ('MPI-${stamp}-${serial}', 'Test', 'Patient ${serial}', '1990-01-01', 'FEMALE', 'SA_CITIZEN', '${stamp}00000${serial}'::text, '1 Test St', '08200000${serial}') returning id`).split("\n")[0];
  const visitId = sql(`insert into demo_clinic.visits (patient_id, facility_id, visit_type, service_stream, visit_datetime)
    values ('${patientId}', '${facilityId}', 'WALK_IN', 'GENERAL', now()) returning id`).split("\n")[0];
  const rxId = sql(`insert into demo_clinic.prescriptions (serial_number, visit_id, patient_id, facility_id, prescriber_id)
    values ('RX-${stamp}-${serial}', '${visitId}', '${patientId}', '${facilityId}', '${p1.id}') returning id`).split("\n")[0];
  // The fourth value is the product the prescriber chose; without it the line is a legacy free-text one.
  for (const [drug, dose, qty, productId] of items) {
    sql(`insert into demo_clinic.prescription_items (prescription_id, drug_name, dosage, quantity, product_id) values ('${rxId}', '${drug}', '${dose}', ${qty}, ${productId ? `'${productId}'` : "null"})`);
  }
  return { rxId, patientId, serial: `RX-${stamp}-${serial}` };
}
const queueItem = async (rxId, drug) => {
  const q = await rx("GET", `/queue?facilityId=${facilityId}`);
  const prescription = q.body.items.find((p) => p.id === rxId);
  return { prescription, item: prescription?.items.find((i) => i.drugName === drug) };
};

console.log("\n== Setup: a product with a soon-expired lot, an expired lot and a fresh lot");
const metformin = await product("MET", `Metformin ${stamp}`);
await receive(metformin.id, "EXP-OLD", 50, 20);
await receive(metformin.id, "EXP-GONE", 30, 20);
await receive(metformin.id, "FRESH", 100, 400);
sql(`update demo_clinic.pharmacy_batches set expiry_date = current_date - 5 where lot_number = 'EXP-GONE' and product_id = '${metformin.id}'`);
check("stock before dispensing = 180", (await available(metformin.id)) === 180);

console.log("\n== Mapping, FEFO and partial dispensing");
// A legacy free-text line: only the prescriber chooses medicines, so the pharmacist can neither pick one nor dispense it.
const legacy = seedPrescription("00", [[`Legacy name ${stamp}`, "1 daily", 5]]);
const legacyItem = (await queueItem(legacy.rxId, `Legacy name ${stamp}`)).item;
check("a free-text line shows as UNMAPPED, with no suggestion", legacyItem.mappingStatus === "UNMAPPED" && legacyItem.productId === null, JSON.stringify(legacyItem));
const refusedLegacy = await rx("POST", `/${legacy.rxId}/items/${legacyItem.id}/dispense`, { body: {} });
check("dispensing it is refused and the message points at the prescriber", refusedLegacy.status === 422 && /prescriber/i.test(refusedLegacy.body.message ?? ""), `(got ${refusedLegacy.status}: ${JSON.stringify(refusedLegacy.body)})`);
const pharmacistPick = await rx("PUT", `/${legacy.rxId}/items/${legacyItem.id}/product`, { body: { productId: metformin.id } });
check("the pharmacist can no longer choose a product for it (endpoint is gone)", pharmacistPick.status === 404 || pharmacistPick.status === 405, `(got ${pharmacistPick.status})`);

const r1 = seedPrescription("01", [[`Metformin tabs ${stamp}`, "1 twice daily", 60, metformin.id]]);
let { item } = await queueItem(r1.rxId, `Metformin tabs ${stamp}`);
check("a prescriber-chosen line arrives CONFIRMED with its product", item && item.mappingStatus === "CONFIRMED" && item.productId === metformin.id, JSON.stringify(item));
check("suggested lot is the soonest non-expired lot (EXP-OLD)", item.suggestedLot?.lot === "EXP-OLD", JSON.stringify(item.suggestedLot));
check("the expired lot is listed as skipped", item.skippedExpiredLots?.some((l) => l.lot === "EXP-GONE"), JSON.stringify(item.skippedExpiredLots));
check("only usable stock (150) is offered", item.availableQuantity === 150, `(got ${item.availableQuantity})`);
const expiredBatch = item.skippedExpiredLots[0].batchId;
const pickExpired = await rx("POST", `/${r1.rxId}/items/${item.id}/dispense`, { body: { batchId: expiredBatch } });
check("choosing the expired lot is refused (409)", pickExpired.status === 409, `(got ${pickExpired.status}: ${JSON.stringify(pickExpired.body)})`);
const part = expectStatus("dispense 20 now (partial)", await rx("POST", `/${r1.rxId}/items/${item.id}/dispense`, { body: { quantity: 20 } }), 200);
check("remaining 40 and item still pending", part.body.remainingQuantity === 40 && part.body.status === "PENDING", JSON.stringify(part.body));
check("deducted from EXP-OLD first", part.body.lots?.[0]?.lot === "EXP-OLD" && part.body.lots[0].quantity === 20, JSON.stringify(part.body.lots));
check("stock is 160 (only the 20 left the shelf)", (await available(metformin.id)) === 160);
const tooMany = await rx("POST", `/${r1.rxId}/items/${item.id}/dispense`, { body: { quantity: 41 } });
check("more than the remainder refused (422)", tooMany.status === 422, `(got ${tooMany.status})`);
const rest = expectStatus("dispense the rest", await rx("POST", `/${r1.rxId}/items/${item.id}/dispense`, { body: {} }), 200);
check("item is now DISPENSED", rest.body.status === "DISPENSED" && rest.body.remainingQuantity === 0, JSON.stringify(rest.body));
check("remaining 40 drawn: 30 left in EXP-OLD, then 10 from FRESH", (rest.body.lots ?? []).length === 2, JSON.stringify(rest.body.lots));

console.log("\n== Patient-linked history");
const ledger = await api("GET", `/ledger?facilityId=${facilityId}&productId=${metformin.id}&type=DISPENSE`);
check("dispense ledger rows carry the patient and RX serial", ledger.body.items.length >= 2 && ledger.body.items.every((e) => e.prescriptionSerial === r1.serial && e.patientName?.includes("Patient 01")), JSON.stringify(ledger.body.items?.[0]));
const byPatient = await api("GET", `/ledger?facilityId=${facilityId}&patientId=${r1.patientId}`);
check("ledger can be filtered by patient", byPatient.status === 200 && byPatient.body.items.length >= 2, `(got ${byPatient.status})`);
const history = await call("GET", `/api/v1/patients/${r1.patientId}/dispensing`, { token });
check("patient dispensing history lists lots and expiry", history.status === 200 && history.body.items.length >= 2 && history.body.items.every((h) => h.lotNumber && h.expiryDate), JSON.stringify(history.body).slice(0, 250));

console.log("\n== Returns");
({ item } = await queueItem(r1.rxId, `Metformin tabs ${stamp}`).catch(() => ({})));
const detail = await rx("GET", `/${r1.rxId}`);
const dispensedItem = detail.body.items[0];
const ret = expectStatus("return 5 unopened", await rx("POST", `/${r1.rxId}/items/${dispensedItem.id}/return`, { body: { quantity: 5, condition: "UNOPENED", reason: "Patient stopped treatment" } }), 200);
check("returned units restocked", ret.body.restocked === true && ret.body.stillReturnable === 55, JSON.stringify(ret.body));
check("stock rose by 5 (160 - 40 + 5 = 125... see below)", (await available(metformin.id)) === 125, `(got ${await available(metformin.id)})`);
const tooBig = await rx("POST", `/${r1.rxId}/items/${dispensedItem.id}/return`, { body: { quantity: 999, condition: "UNOPENED", reason: "x" } });
check("returning more than was dispensed refused (422)", tooBig.status === 422, `(got ${tooBig.status})`);

console.log("\n== Collection: skip items without stock, never fail the whole hand-over");
const scarce = await product("SCR", `Scarce ${stamp}`);
const r2 = seedPrescription("02", [[`Metformin tabs ${stamp}`, "1 daily", 10, metformin.id], [`Scarce ${stamp}`, "1 daily", 5, scarce.id]]);
const collect = await rx("POST", `/${r2.rxId}/collect`, { body: { collectedByPatient: true, idVerified: true } });
expectStatus("collect with one item out of stock", collect, 200);
check("one item handed over, one skipped for no stock", collect.body.handedOver?.length === 1 && collect.body.skipped?.length === 1 && collect.body.skipped[0].reason === "NO_USABLE_STOCK", JSON.stringify(collect.body));
const third = await rx("POST", `/${r2.rxId}/collect`, { body: { collectedByPatient: false, idVerified: false, collector: { name: "Sam", idType: "SA_ID", idNumber: "8501015800088", relationship: "Spouse", authorisationType: "WRITTEN" } } });
check("third-party collection requires the ID check (422)", third.status === 422, `(got ${third.status}: ${JSON.stringify(third.body)})`);

console.log("\n== Schedule 6: witness rule and register");
const morphine = await product("MOR", `Morphine ${stamp}`, { schedule: "S6" });
await receive(morphine.id, "MOR-1", 50, 400);
const intake = await api("GET", `/schedule-register?facilityId=${facilityId}&productId=${morphine.id}`);
check("receiving a scheduled medicine put it in the register automatically (balance 50)", intake.body.currentBalance === 50 && intake.body.items[0]?.kind === "RECEIVED", JSON.stringify(intake.body).slice(0, 250));
const r3 = seedPrescription("03", [[`Morphine tabs ${stamp}`, "1 at night", 5, morphine.id]]);
const q3 = (await rx("GET", `/queue?facilityId=${facilityId}`)).body.items.find((p) => p.id === r3.rxId);
const mi = q3.items[0];
const noWitness = await rx("POST", `/${r3.rxId}/items/${mi.id}/dispense`, { body: {} });
check("S6 dispense without a witness refused (422)", noWitness.status === 422, `(got ${noWitness.status}: ${JSON.stringify(noWitness.body)})`);
const self = await rx("POST", `/${r3.rxId}/items/${mi.id}/dispense`, { body: { witnessStaffId: p1.id, witnessPassword: "ChangeMe123!" } });
check("a pharmacist cannot witness themselves (422)", self.status === 422, `(got ${self.status})`);
const witnessed = await rx("POST", `/${r3.rxId}/items/${mi.id}/dispense`, { body: { witnessStaffId: p2.id, witnessPassword: "ChangeMe123!" } });
expectStatus("S6 dispense with a valid second pharmacist", witnessed, 200);
const register = await api("GET", `/schedule-register?facilityId=${facilityId}&productId=${morphine.id}`);
check("register shows the dispensing, witness and running balance 45", register.body.currentBalance === 45 && register.body.items.some((e) => e.kind === "DISPENSED" && e.rxSerial === r3.serial && e.witnessedByName), JSON.stringify(register.body).slice(0, 300));

summary();
