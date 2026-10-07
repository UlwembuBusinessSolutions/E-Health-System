// Partial dispensing when stock runs short, and finishing the prescription after a restock.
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


// The prescriber chose the product when the prescription was written, so there is nothing to match here.
const itemIdOf = async (rxId, drug) => (await queueItem(rxId, drug)).item.id;
const dispense = (rxId, itemId, body = {}) => rx("POST", `/${rxId}/items/${itemId}/dispense`, { body });
const inQueue = async (rxId) => (await rx("GET", `/queue?facilityId=${facilityId}`)).body.items.some((p) => p.id === rxId);

console.log("\n== A. One medicine, stock covers only part of it");
const amox = await product("AMX", `Amoxicillin ${stamp}`);
await receive(amox.id, "AMX-1", 20, 300);
const rA = seedPrescription("11", [[`Amoxicillin caps ${stamp}`, "1 three times daily", 60, amox.id]]);
const amoxItem = await itemIdOf(rA.rxId, `Amoxicillin caps ${stamp}`);
const amoxView = async () => (await queueItem(rA.rxId, `Amoxicillin caps ${stamp}`)).item;
let view = await amoxView();
check("queue shows 20 available against 60 prescribed", view.availableQuantity === 20 && view.remainingQuantity === 60, JSON.stringify(view));
const tooMuch = await dispense(rA.rxId, amoxItem, { quantity: 60 });
check("asking for 60 when only 20 exist is refused, nothing leaves the shelf", tooMuch.status >= 400 && (await available(amox.id)) === 20, `(got ${tooMuch.status}: ${JSON.stringify(tooMuch.body)})`);
const first = expectStatus("dispense the 20 that exist", await dispense(rA.rxId, amoxItem, { quantity: 20 }), 200);
check("40 still owed and item stays PENDING", first.body.remainingQuantity === 40 && first.body.status === "PENDING", JSON.stringify(first.body));
check("shelf is empty", (await available(amox.id)) === 0);
view = await amoxView();
check("prescription is still in the queue with 40 owed", view?.remainingQuantity === 40, JSON.stringify(view));
const none = await dispense(rA.rxId, amoxItem, { quantity: 10 });
check("dispensing while out of stock is refused", none.status >= 400, `(got ${none.status}: ${JSON.stringify(none.body)})`);
view = await amoxView();
check("refusal changed nothing (still owed 40, stock 0)", view?.remainingQuantity === 40 && (await available(amox.id)) === 0);

console.log("\n   ...stock arrives later");
await receive(amox.id, "AMX-2", 100, 300);
view = await amoxView();
check("queue now shows stock for the 40 owed", view?.availableQuantity === 100 && view?.suggestedLot?.lot === "AMX-2", JSON.stringify(view));
const second = expectStatus("dispense the remaining 40", await dispense(rA.rxId, amoxItem), 200);
check("item is DISPENSED, nothing owed", second.body.status === "DISPENSED" && second.body.remainingQuantity === 0, JSON.stringify(second.body));
check("40 taken from the new lot, 60 left", (await available(amox.id)) === 60 && second.body.lots?.[0]?.lot === "AMX-2", JSON.stringify(second.body.lots));
check("prescription has left the pending queue", !(await inQueue(rA.rxId)));
const ledgerA = await api("GET", `/ledger?facilityId=${facilityId}&productId=${amox.id}&type=DISPENSE`);
check("ledger shows both dispenses against the patient", ledgerA.body.items.length === 2 && ledgerA.body.items.every((e) => e.prescriptionSerial === rA.serial), JSON.stringify(ledgerA.body.items));

console.log("\n== B. Two medicines, one is out of stock");
const ibu = await product("IBU", `Ibuprofen ${stamp}`);
const cet = await product("CET", `Cetirizine ${stamp}`);
await receive(ibu.id, "IBU-1", 50, 300);
const rB = seedPrescription("12", [[`Ibuprofen tabs ${stamp}`, "1 as needed", 30, ibu.id], [`Cetirizine tabs ${stamp}`, "1 at night", 14, cet.id]]);
const ibuItem = await itemIdOf(rB.rxId, `Ibuprofen tabs ${stamp}`);
const cetItem = await itemIdOf(rB.rxId, `Cetirizine tabs ${stamp}`);
const cetView = (await queueItem(rB.rxId, `Cetirizine tabs ${stamp}`)).item;
check("out-of-stock item reports 0 available", cetView.availableQuantity === 0, JSON.stringify(cetView));
const noCet = await dispense(rB.rxId, cetItem);
check("out-of-stock medicine cannot be dispensed", noCet.status >= 400, `(got ${noCet.status}: ${JSON.stringify(noCet.body)})`);
expectStatus("dispense the in-stock medicine anyway", await dispense(rB.rxId, ibuItem), 200);
const half = await queueItem(rB.rxId, `Cetirizine tabs ${stamp}`);
check("prescription stays queued for the missing medicine", !!half.prescription && half.item?.remainingQuantity === 14, JSON.stringify(half.prescription?.items?.map((i) => [i.drugName, i.status, i.remainingQuantity])));
await receive(cet.id, "CET-1", 28, 300);
expectStatus("dispense the other medicine once it is in stock", await dispense(rB.rxId, cetItem), 200);
const done = await rx("GET", `/${rB.rxId}`);
check("both items DISPENSED", done.body.items.every((i) => i.status === "DISPENSED"), JSON.stringify(done.body.items?.map((i) => [i.drugName, i.status])));
check("prescription left the queue", !(await inQueue(rB.rxId)));
check("stock: ibuprofen 20 left, cetirizine 14 left", (await available(ibu.id)) === 20 && (await available(cet.id)) === 14);

summary();
