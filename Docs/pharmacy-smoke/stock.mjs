// Stock-side acceptance checks against the real running API:
// suppliers, products, receiving, idempotency, adjustments, reversal, ledger, concurrency.
import { readFileSync, writeFileSync } from "node:fs";
import { call, check, expectStatus, newKey, summary } from "./lib.mjs";

const { facilityId, p1 } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const token = p1.token;
const api = (method, path, opts = {}) => call(method, `/api/v1/pharmacy${path}`, { token, ...opts });
const stamp = Date.now().toString().slice(-6);
const letters = stamp.replace(/d/g, (d) => "abcdefghij"[d]);
const future = (days) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);

console.log("\n== Suppliers");
const supA = expectStatus("create supplier", await api("POST", "/suppliers", { body: { name: `${letters} MedSupply Wholesalers` } }), 201);
const near = await api("POST", "/suppliers", { body: { name: `${letters} MedSupply` } });
check("similar name warns (409, similar=true)", near.status === 409 && near.body.code === "DUPLICATE_SUPPLIER" && near.body.similar === true, JSON.stringify(near.body));
const exact = await api("POST", "/suppliers", { body: { name: `${letters} MedSupply Wholesalers (Pty) Ltd` } });
check("same name once suffixes are ignored is blocked (409, similar=false)", exact.status === 409 && exact.body.similar === false, JSON.stringify(exact.body));
const supB = expectStatus("confirmDistinct overrides a similar warning", await api("POST", "/suppliers", { body: { name: `${letters} MedSupply`, confirmDistinct: true } }), 201);
const supList = await api("GET", `/suppliers?q=${letters}&facilityId=${facilityId}`);
check("supplier search finds both", supList.status === 200 && supList.body.items.length === 2);

console.log("\n== Products");
const makeProduct = async (code, name, extra = {}) => {
  const res = await api("POST", "/products", {
    body: { code: `${code}-${stamp}`, displayName: name, category: "MEDICINE", baseUnit: "TABLET", packSize: 30,
      batchTracked: true, expiryTracked: true, facilityId, reorderThreshold: 40, targetQuantity: 300, ...extra },
  });
  expectStatus(`create product ${name}`, res, 201);
  return res.body;
};
const para = await makeProduct("PARA", `Paracetamol ${stamp}`);
const dup = await api("POST", "/products", { body: { code: `PARA-${stamp}`, displayName: "x", category: "MEDICINE", baseUnit: "TABLET", batchTracked: true, expiryTracked: true, facilityId } });
check("duplicate product code rejected", dup.status === 409, `(got ${dup.status})`);
const glucometer = await makeProduct("GLUC", `Glucometer ${stamp}`, { category: "DEVICE", baseUnit: "EACH", batchTracked: false, expiryTracked: false, serialTracked: true, packSize: null });
const bad = await api("POST", "/products", { body: { code: `BAD-${stamp}`, displayName: "bad", category: "DEVICE", baseUnit: "EACH", batchTracked: true, expiryTracked: true, serialTracked: true, facilityId } });
check("serial + lot tracking together refused", bad.status === 422, `(got ${bad.status})`);

console.log("\n== Receiving");
const receiveBody = (lot, packs = 3, supplierId = supA.body.id, extra = {}) => ({
  facilityId, supplierId, invoiceNumber: `INV-${stamp}-${lot}`,
  lines: [{ productId: para.id, lotNumber: lot, expiryDate: future(400), expiryPrecision: "DAY", packs, packSizeUsed: 30, baseQuantity: packs * 30, ...extra }],
});
const key1 = newKey();
const rec1 = expectStatus("receive 3 packs x 30", await api("POST", "/receipts", { body: receiveBody("LOT-A"), headers: { "Idempotency-Key": key1 } }), 201);
let stock = await api("GET", `/stock?facilityId=${facilityId}&q=Paracetamol ${stamp}`);
const row = () => stock.body.items.find((r) => r.productId === para.id);
check("stock shows exactly 90", row()?.available === 90, JSON.stringify(row()));
const retry = await api("POST", "/receipts", { body: receiveBody("LOT-A"), headers: { "Idempotency-Key": key1 } });
check("retry with same key replays the original receipt", retry.status === 201 && retry.body.id === rec1.body.id, JSON.stringify(retry.body));
stock = await api("GET", `/stock?facilityId=${facilityId}&q=Paracetamol ${stamp}`);
check("retry did not add stock (still 90)", row()?.available === 90);
const changed = await api("POST", "/receipts", { body: receiveBody("LOT-A", 5), headers: { "Idempotency-Key": key1 } });
check("same key with a different body rejected (409)", changed.status === 409, `(got ${changed.status})`);
const pastExpiry = await api("POST", "/receipts", { body: receiveBody("LOT-OLD", 1, supA.body.id, { expiryDate: "2020-01-01" }), headers: { "Idempotency-Key": newKey() } });
check("expired stock cannot be received (422)", pastExpiry.status === 422, `(got ${pastExpiry.status}: ${JSON.stringify(pastExpiry.body)})`);

console.log("\n== Adjust stock");
const batches = await api("GET", `/products/${para.id}/batches`);
const lotA = batches.body.items.find((b) => b.lotNumber === "LOT-A");
check("lot listed with 90", lotA?.quantity === 90, JSON.stringify(batches.body));
const adjust = (body) => api("POST", "/adjustments", { body: { facilityId, productId: para.id, batchId: lotA.batchId, ...body }, headers: { "Idempotency-Key": newKey() } });
expectStatus("remove 12 expired", await adjust({ mode: "REMOVE", quantity: 12, reason: "EXPIRED" }), 201);
check("OTHER without note refused (422)", (await adjust({ mode: "REMOVE", quantity: 1, reason: "OTHER" })).status === 422);
check("wrong-direction reason refused (422)", (await adjust({ mode: "REMOVE", quantity: 1, reason: "FOUND_IN_COUNT" })).status === 422);
check("remove more than the lot holds refused (422)", (await adjust({ mode: "REMOVE", quantity: 500, reason: "DAMAGED" })).status === 422);
expectStatus("add 2 found in a count", await adjust({ mode: "ADD", quantity: 2, reason: "FOUND_IN_COUNT" }), 201);
stock = await api("GET", `/stock?facilityId=${facilityId}&q=Paracetamol ${stamp}`);
check("balance is 90 - 12 + 2 = 80", row()?.available === 80, JSON.stringify(row()));

console.log("\n== Reversal rules");
const rec2 = expectStatus("second receipt (LOT-B)", await api("POST", "/receipts", { body: receiveBody("LOT-B", 1, supB.body.id), headers: { "Idempotency-Key": newKey() } }), 201);
const used = await api("POST", `/receipts/${rec1.body.id}/reverse`, { body: { reason: "Wrong quantity" } });
check("receipt whose stock was partly used cannot be reversed (409)", used.status === 409, `(got ${used.status}: ${JSON.stringify(used.body)})`);
const unused = await api("POST", `/receipts/${rec2.body.id}/reverse`, { body: { reason: "Entered against the wrong supplier" } });
expectStatus("unused receipt reverses", unused, 200);
const again = await api("POST", `/receipts/${rec2.body.id}/reverse`, { body: {} });
check("reversing twice refused (409)", again.status === 409, `(got ${again.status})`);
const receiptList = await api("GET", `/receipts?facilityId=${facilityId}&q=${stamp}`);
check("receipt list shows both with correct status", receiptList.status === 200 && receiptList.body.items.some((r) => r.id === rec2.body.id && r.status === "REVERSED") && receiptList.body.items.some((r) => r.id === rec1.body.id && r.usedStock === true), JSON.stringify(receiptList.body).slice(0, 300));

console.log("\n== Ledger");
const ledger = await api("GET", `/ledger?facilityId=${facilityId}&productId=${para.id}`);
expectStatus("ledger lists movements", ledger, 200);
check("ledger has receipt + 2 adjustments + receipt + reversal", ledger.body.items.length >= 5, `(got ${ledger.body.items?.length})`);
check("ledger rows carry supplier name", ledger.body.items.some((e) => e.supplierName?.includes("MedSupply")), JSON.stringify(ledger.body.items[0]));
const filtered = await api("GET", `/ledger?facilityId=${facilityId}&productId=${para.id}&type=WRITE_OFF,ADJUSTMENT_POSITIVE`);
check("type list filter works", filtered.status === 200 && filtered.body.items.every((e) => ["WRITE_OFF", "ADJUSTMENT_POSITIVE"].includes(e.type)) && filtered.body.items.length === 2, JSON.stringify(filtered.body).slice(0, 200));
check("typeCounts returned", !!filtered.body.typeCounts, JSON.stringify(Object.keys(filtered.body)));
const history = await api("GET", `/products/${para.id}/history?facilityId=${facilityId}`);
check("product history has running balance", history.status === 200 && history.body.items.some((e) => typeof e.runningBalance === "number"), JSON.stringify(history.body).slice(0, 200));
const dash = await api("GET", `/dashboard?facilityId=${facilityId}`);
check("dashboard returns counts", dash.status === 200 && typeof dash.body.lowCount === "number", JSON.stringify(dash.body));

console.log("\n== Concurrency: 12 simultaneous removes of 10 units from a lot holding 80");
const results = await Promise.all(Array.from({ length: 12 }, () => adjust({ mode: "REMOVE", quantity: 10, reason: "DAMAGED" })));
const ok = results.filter((r) => r.status === 201).length;
const refused = results.filter((r) => r.status === 422 || r.status === 409).length;
stock = await api("GET", `/stock?facilityId=${facilityId}&q=Paracetamol ${stamp}`);
check("exactly 8 succeed and 4 are refused", ok === 8 && refused === 4, `(ok=${ok}, refused=${refused}, other=${results.map((r) => r.status).join(",")})`);
check("final balance is 0, never negative", row()?.available === 0, JSON.stringify(row()));

writeFileSync(new URL("./stock-ids.json", import.meta.url), JSON.stringify({ paraId: para.id, glucometerId: glucometer.id, supplierId: supA.body.id, supplierBId: supB.body.id, stamp }, null, 2));
summary();
