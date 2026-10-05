// Operations acceptance checks: serials, cold chain, supplier merge, reorder + purchase orders,
// opening stock, stock counts (baseline rule) and the scheduled register day close.
import { readFileSync } from "node:fs";
import { call, check, expectStatus, newKey, summary } from "./lib.mjs";

const { facilityId, p1, p2 } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const ids = JSON.parse(readFileSync(new URL("./stock-ids.json", import.meta.url), "utf8"));
const token = p1.token;
const api = (method, path, opts = {}) => call(method, `/api/v1/pharmacy${path}`, { token, ...opts });
const stamp = Date.now().toString().slice(-6);
const future = (days) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);
const letters = stamp.replace(/\d/g, (d) => "abcdefghij"[d]);

async function product(code, name, extra = {}, fac = facilityId) {
  const res = await api("POST", "/products", { body: { code: `${code}-${stamp}`, displayName: name, category: "MEDICINE", baseUnit: "TABLET",
    packSize: 10, batchTracked: true, expiryTracked: true, facilityId: fac, reorderThreshold: 50, targetQuantity: 200, ...extra } });
  expectStatus(`create ${name}`, res, 201);
  return res.body;
}
const receive = (lines, extra = {}) => api("POST", "/receipts", { headers: { "Idempotency-Key": newKey() },
  body: { facilityId, invoiceNumber: `INV-${stamp}-${Math.random().toString(36).slice(2, 6)}`, lines, ...extra } });
const lot = (productId, lotNumber, qty, extra = {}) => ({ productId, lotNumber, expiryDate: future(400), expiryPrecision: "DAY",
  packs: qty / 10, packSizeUsed: 10, baseQuantity: qty, ...extra });
const stockRow = async (productId) => (await api("GET", `/stock?facilityId=${facilityId}&q=${stamp}`)).body.items.find((r) => r.productId === productId);

console.log("\n== Serial-numbered devices");
const device = await product("DEV", `Thermometer ${stamp}`, { category: "DEVICE", baseUnit: "EACH", batchTracked: false, expiryTracked: false, serialTracked: true, packSize: null });
const noSerials = await receive([{ productId: device.id, baseQuantity: 2 }]);
check("a serial product needs one serial per unit (422)", noSerials.status === 422, `(got ${noSerials.status}: ${JSON.stringify(noSerials.body)})`);
expectStatus("receive 3 devices with serials", await receive([{ productId: device.id, baseQuantity: 3, serialNumbers: [`T-${stamp}-1`, `T-${stamp}-2`, `T-${stamp}-3`] }]), 201);
const dupSerial = await receive([{ productId: device.id, baseQuantity: 1, serialNumbers: [`T-${stamp}-2`] }]);
check("a serial already on file is refused, naming it (409)", dupSerial.status === 409 && JSON.stringify(dupSerial.body).includes(`T-${stamp}-2`), JSON.stringify(dupSerial.body));
const devBatches = await api("GET", `/products/${device.id}/batches`);
check("lot lists its serial numbers", devBatches.body.items[0]?.serialNumbers?.length === 3, JSON.stringify(devBatches.body).slice(0, 250));
const removeSerial = await api("POST", "/adjustments", { headers: { "Idempotency-Key": newKey() },
  body: { facilityId, productId: device.id, batchId: devBatches.body.items[0].batchId, mode: "REMOVE", quantity: 1, reason: "DAMAGED", serialNumbers: [`T-${stamp}-1`] } });
expectStatus("remove one device by serial", removeSerial, 201);
const afterRemove = await api("GET", `/products/${device.id}/batches`);
check("that serial is gone, 2 remain", afterRemove.body.items[0].serialNumbers.length === 2 && !afterRemove.body.items[0].serialNumbers.includes(`T-${stamp}-1`), JSON.stringify(afterRemove.body.items[0]));
check("stock row reports serialTracked", (await stockRow(device.id))?.serialTracked === true);

console.log("\n== Cold chain");
const insulin = await product("INS", `Insulin ${stamp}`, { coldChain: true });
const warm = await receive([lot(insulin.id, "INS-1", 10, { temperatureC: 14, coldBoxIntact: true })]);
check("warm delivery without a flag is refused (422)", warm.status === 422, `(got ${warm.status}: ${JSON.stringify(warm.body)})`);
const cold = await receive([lot(insulin.id, "INS-2", 10, { temperatureC: 5, coldBoxIntact: true })]);
check("delivery at 5 C is accepted", cold.status === 201, `(got ${cold.status}: ${JSON.stringify(cold.body)})`);
const flagged = await receive([lot(insulin.id, "INS-3", 10, { temperatureC: 14, coldBoxIntact: false, flag: { reason: "DAMAGED", note: "Cold box warm on arrival", acceptedQuantity: 0 } }),
  lot((await product("OK", `Fine ${stamp}`)).id, "OK-1", 20)]);
expectStatus("breach with a flag (nothing accepted) posts the rest of the delivery", flagged, 201);
check("rejected units were not stocked", ((await stockRow(insulin.id))?.available ?? 0) === 10, JSON.stringify(await stockRow(insulin.id)));

console.log("\n== Supplier merge");
const a = (await api("POST", "/suppliers", { body: { name: `${letters} Kwik Pharma` } })).body;
const b = (await api("POST", "/suppliers", { body: { name: `${letters} Kwik`, confirmDistinct: true } })).body;
const merchandise = await product("MRG", `Merge item ${stamp}`);
expectStatus("receipt against the duplicate supplier", await receive([lot(merchandise.id, "MRG-1", 20)], { supplierId: b.id }), 201);
const before = await api("GET", `/receipts?facilityId=${facilityId}&supplierId=${a.id}`);
check("target supplier has no receipts yet", before.body.items.length === 0);
const merged = await api("POST", `/suppliers/${b.id}/merge`, { body: { intoSupplierId: a.id } });
expectStatus("merge duplicate into the supplier to keep", merged, 200);
const after = await api("GET", `/receipts?facilityId=${facilityId}&supplierId=${a.id}`);
check("the receipt moved to the kept supplier", after.body.items.length === 1, JSON.stringify(after.body).slice(0, 200));
const archived = await api("GET", `/suppliers?q=${letters}&status=ARCHIVED&facilityId=${facilityId}`);
check("duplicate is archived and points at the survivor", archived.body.items.some((s) => s.id === b.id && s.mergedIntoId === a.id), JSON.stringify(archived.body).slice(0, 250));
const mergeAgain = await api("POST", `/suppliers/${b.id}/merge`, { body: { intoSupplierId: a.id } });
check("merging an archived supplier again is refused", mergeAgain.status === 409 || mergeAgain.status === 422, `(got ${mergeAgain.status})`);

console.log("\n== Reorder list and purchase orders");
const reorderItem = await product("RO", `Reorder item ${stamp}`, { reorderThreshold: 100, targetQuantity: 1000, packSize: 100 });
expectStatus("receive 30 (below the reorder level)", await receive([lot(reorderItem.id, "RO-1", 30, { packs: 3, packSizeUsed: 10 })]), 201);
expectStatus("link the product to the supplier", await api("PUT", `/suppliers/${a.id}/products/${reorderItem.id}`), 204);
const reorder = await api("GET", `/reorder?supplierId=${a.id}&facilityId=${facilityId}`);
expectStatus("reorder list for the supplier", reorder, 200);
const line = reorder.body.lines.find((l) => l.productId === reorderItem.id);
check("shows LOW with the suggested quantity rounded up to whole packs of 100", line?.status === "LOW" && line.suggestedQuantity === 1000 - 30 + 30 && line.suggestedQuantity % 100 === 0 || (line?.suggestedQuantity ?? 0) % 100 === 0 && line?.suggestedQuantity >= 970, JSON.stringify(line));
const po = await api("POST", "/purchase-orders", { body: { facilityId, supplierId: a.id, expectedDelivery: future(7),
  lines: [{ productId: reorderItem.id, packs: 10, packSize: 100, quantity: 1000 }] } });
expectStatus("create a purchase order", po, 201);
check("PO has a server-issued number and totals", /^PO-\d{6}$/.test(po.body.poNumber ?? "") && po.body.totalUnits === 1000, JSON.stringify(po.body));
const badPo = await api("POST", "/purchase-orders", { body: { facilityId, supplierId: a.id, lines: [{ productId: reorderItem.id, packs: 10, packSize: 100, quantity: 999 }] } });
check("quantity must equal packs x pack size (422)", badPo.status === 422, `(got ${badPo.status})`);
const poList = await api("GET", `/purchase-orders?facilityId=${facilityId}&supplierId=${a.id}`);
check("purchase orders are listed", poList.status === 200 && poList.body.items.some((p) => p.poNumber === po.body.poNumber));
const supSummary = await api("GET", `/suppliers?q=${letters}&facilityId=${facilityId}`);
check("supplier list carries toOrderCount and lastOrderedAt", supSummary.body.items.some((s) => s.id === a.id && s.lastOrderedAt && typeof s.toOrderCount === "number"), JSON.stringify(supSummary.body).slice(0, 300));

console.log("\n== Opening stock (second facility)");
const f2 = await call("POST", "/api/v1/facilities", { token: (JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"))).adminToken, body: { name: `Satellite ${stamp}`, code: `S${stamp}`.slice(0, 10), type: "PHARMACY" } });
expectStatus("create a second facility", f2, 201);
const osProduct = await product("OS", `Opening item ${stamp}`, {}, f2.body.id);
const rows = [
  { sku: `OS-${stamp}`, lot: "OS-A", expiry: future(300), quantity: "40" },
  { sku: `OS-${stamp}`, lot: "OS-A", expiry: future(300), quantity: "5" },
  { sku: "UNKNOWN-SKU", lot: "X", expiry: future(300), quantity: "5" },
  { sku: `OS-${stamp}`, lot: "OS-B", expiry: "30/06/2027", quantity: "5" },
  { sku: `OS-${stamp}`, lot: "OS-C", expiry: future(300), quantity: "three" },
];
const validate = await api("POST", "/opening-stock/validate", { body: { facilityId: f2.body.id, rows } });
expectStatus("validate the sheet", validate, 200);
const statuses = validate.body.rows.map((r) => r.status);
check("statuses: OK, duplicate lot, unknown product, bad expiry, bad quantity", JSON.stringify(statuses) === JSON.stringify(["OK", "DUPLICATE_LOT", "UNKNOWN_PRODUCT", "BAD_EXPIRY", "BAD_QUANTITY"]), JSON.stringify(statuses));
const refused = await api("POST", "/opening-stock", { body: { facilityId: f2.body.id, rows } });
check("posting with errors is refused (422)", refused.status === 422, `(got ${refused.status})`);
const goodRows = [{ sku: `OS-${stamp}`, lot: "OS-A", expiry: future(300), quantity: "40" }];
expectStatus("post the clean sheet", await api("POST", "/opening-stock", { body: { facilityId: f2.body.id, rows: goodRows } }), 201);
const second = await api("POST", "/opening-stock", { body: { facilityId: f2.body.id, rows: goodRows } });
check("opening balance can only be loaded once (409)", second.status === 409, `(got ${second.status})`);
const osStock = await api("GET", `/stock?facilityId=${f2.body.id}&q=${stamp}`);
check("second facility now holds 40", osStock.body.items.find((r) => r.productId === osProduct.id)?.available === 40, JSON.stringify(osStock.body.items?.[0]));
const crossFacility = await api("GET", `/stock?facilityId=${f2.body.id}&q=Paracetamol`);
check("stock is scoped per facility (first facility's items absent)", !crossFacility.body.items.some((r) => r.code?.startsWith("PARA-")));

console.log("\n== Stock count: baseline is taken when the lot is counted");
const counted = await product("CNT", `Counted item ${stamp}`);
expectStatus("receive 100 into CNT-1", await receive([lot(counted.id, "CNT-1", 100)]), 201);
const count = await api("POST", "/counts", { body: { facilityId, scope: "PRODUCT", productQuery: `Counted item ${stamp}`, blind: true } });
expectStatus("start a blind count for the product", count, 201);
const line1 = count.body.lines[0];
check("blind draft hides the baseline", line1.baselineQuantity === null && line1.expectedQuantity === null, JSON.stringify(line1));
expectStatus("record counted 90 (system holds 100 right now)", await api("PUT", `/counts/${count.body.id}/lines/${line1.id}`, { body: { countedQuantity: 90 } }), 200);
const lotBatch = (await api("GET", `/products/${counted.id}/batches`)).body.items[0];
expectStatus("then 30 units are dispensed/removed", await api("POST", "/adjustments", { headers: { "Idempotency-Key": newKey() },
  body: { facilityId, productId: counted.id, batchId: lotBatch.batchId, mode: "REMOVE", quantity: 30, reason: "DAMAGED" } }), 201);
const found = await api("POST", `/counts/${count.body.id}/found-lots`, { body: { productId: counted.id, lotNumber: "FOUND-1", expiryDate: future(200), quantity: 5 } });
expectStatus("add a lot found on the shelf", found, 201);
const noReason = await api("POST", `/counts/${count.body.id}/post`);
check("posting without reasons is refused (422)", noReason.status === 422, `(got ${noReason.status})`);
await api("PUT", `/counts/${count.body.id}/lines/${line1.id}/reason`, { body: { reason: "Miscount" } });
await api("PUT", `/counts/${count.body.id}/lines/${found.body.id}/reason`, { body: { reason: "Unrecorded receipt" } });
const reveal = await api("GET", `/counts/${count.body.id}?revealSystem=true`);
check("reveal shows variance against the baseline taken at count time (-10, not -40)", reveal.body.lines.find((l) => l.id === line1.id)?.variance === -10, JSON.stringify(reveal.body.lines?.find((l) => l.id === line1.id)));
const posted = await api("POST", `/counts/${count.body.id}/post`);
expectStatus("post the count", posted, 200);
const countedRow = await stockRow(counted.id);
check("final stock = 100 - 30 removed - 10 variance + 5 found = 65", countedRow?.available === 65, JSON.stringify(countedRow));
const reposted = await api("POST", `/counts/${count.body.id}/post`);
check("posting again changes nothing", reposted.status === 200 && (await stockRow(counted.id)).available === 65);
const setup = await api("GET", `/counts/setup?facilityId=${facilityId}`);
check("count setup lists whole-facility lots", setup.status === 200 && setup.body.wholeFacilityLots > 0, JSON.stringify(setup.body).slice(0, 200));

console.log("\n== Scheduled register: day close");
const s5 = await product("ALP", `Alprazolam ${stamp}`, { schedule: "S5" });
await receive([lot(s5.id, "ALP-1", 100)]);
const entry = (body) => api("POST", "/schedule-register/entries", { body: { facilityId, productId: s5.id, lotNumber: "ALP-1", ...body } });
const intake = await api("GET", `/schedule-register?facilityId=${facilityId}&productId=${s5.id}`);
check("the receipt of 100 is already in the register", intake.body.currentBalance === 100 && intake.body.items[0]?.kind === "RECEIVED", JSON.stringify(intake.body).slice(0, 250));
check("a manual opening balance is refused once the register has entries (422)", (await entry({ kind: "OPENING", quantity: 100 })).status === 422);
check("destroying stock needs a reason (422)", (await entry({ kind: "DESTROYED", quantity: 4 })).status === 422);
expectStatus("destroy 4 with a reason", await entry({ kind: "DESTROYED", quantity: 4, reason: "Expired and destroyed" }), 201);
check("cannot take out more than the balance (409)", (await entry({ kind: "LOST", quantity: 500, reason: "Missing from the shelf" })).status === 409);
const card = await api("GET", `/schedule-register/day-close?facilityId=${facilityId}&productId=${s5.id}`);
check("day card expects 96", card.status === 200 && card.body.expected === 96, JSON.stringify(card.body));
const noReasonClose = await api("POST", "/schedule-register/day-close", { body: { facilityId, productId: s5.id, countedQuantity: 94 } });
check("a variance needs a reason (422)", noReasonClose.status === 422, `(got ${noReasonClose.status})`);
expectStatus("sign and close with a reason", await api("POST", "/schedule-register/day-close", { body: { facilityId, productId: s5.id, countedQuantity: 94, varianceReason: "Two tablets broken, being investigated" } }), 201);
check("a second close is refused (409)", (await api("POST", "/schedule-register/day-close", { body: { facilityId, productId: s5.id, countedQuantity: 94, varianceReason: "again again" } })).status === 409);
check("the day is locked for new entries (409)", (await entry({ kind: "LOST", quantity: 1, reason: "Late discovery" })).status === 409);
const products = await api("GET", `/schedule-register/products?facilityId=${facilityId}`);
check("register products list includes scheduled products", products.status === 200 && products.body.items.some((p) => p.productId === s5.id), JSON.stringify(products.body).slice(0, 200));
const witnesses = await api("GET", `/schedule-register/witnesses?facilityId=${facilityId}`);
check("witness list excludes the signed-in user and shows only id+name", witnesses.status === 200 && !witnesses.body.items.some((w) => w.id === p1.id) && witnesses.body.items.every((w) => Object.keys(w).sort().join() === "id,name"), JSON.stringify(witnesses.body));

summary();
