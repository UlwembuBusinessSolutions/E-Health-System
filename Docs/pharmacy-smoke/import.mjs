// CSV import acceptance checks against the real running API: check verdicts, problem rows,
// products created, receipts grouped by supplier and invoice, the scheduled register,
// duplicate-invoice warning, and undo (including the cases where undo must refuse).
import { readFileSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { call, check, expectStatus, newKey, summary } from "./lib.mjs";

const { facilityId, p1 } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const token = p1.token;
const api = (method, path, opts = {}) => call(method, `/api/v1/pharmacy${path}`, { token, ...opts });
const stamp = Date.now().toString().slice(-6);
const future = (days) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);

const PSQL = process.env.PSQL ?? "psql";
const sql = (statement) => execFileSync(PSQL, ["-h", "localhost", "-p", process.env.PGPORT ?? "5543", "-U", "ulwembu", "-d", "ulwembu", "-At", "-c", statement],
  { env: { ...process.env, PGPASSWORD: "ulwembu_dev_local" } }).toString().split(/\r?\n/)[0].trim();

const row = (fields) => ({ sku: "", name: "", category: "", unit: "", packSize: "", schedule: "", lot: "", expiry: "", quantity: "", supplier: "", invoice: "", confirmNewProduct: false, ...fields });
const checkFile = (rows, extra = {}) => api("POST", "/import/check", { body: { rows, ...extra } });
const runFile = (rows, extra = {}) => api("POST", "/import", { body: { facilityId, fileName: "october-delivery.csv", rows, ...extra } });
const stockOf = async (code) => {
  const s = await api("GET", `/stock?facilityId=${facilityId}&q=${code}`);
  return s.body.items.find((r) => r.sku === code || r.code === code || r.displayName?.includes(code));
};
const onShelf = async (code) => (await stockOf(code))?.available ?? 0;

console.log("\n== Setup: one product and two suppliers that already exist");
const existingCode = `AMOX${stamp}`;
const created = expectStatus("existing product", await api("POST", "/products", { body: { code: existingCode, displayName: `Amoxicillin ${stamp}`, category: "MEDICINE", baseUnit: "CAPSULE", packSize: 20, batchTracked: true, expiryTracked: true, facilityId } }), 201);
const medSupply = expectStatus("supplier MedSupply", await api("POST", "/suppliers", { body: { name: `Medsupply${stamp} Wholesalers` } }), 201);
const otherSupplier = expectStatus("supplier Other", await api("POST", "/suppliers", { body: { name: `Pharmadist${stamp} Trading` } }), 201);

console.log("\n== Check: every kind of row");
const NEWP = `IBU${stamp}`, SYR = `SYR${stamp}`, MORPH = `MORPH${stamp}`;
const file = [
  row({ sku: existingCode, lot: "AX2388", expiry: future(300), quantity: "240" }),                                       // 1 restock
  row({ sku: NEWP, name: `Ibuprofen ${stamp}`, unit: "tablets", lot: "IB4410", expiry: future(400), quantity: "500" }),   // 2 new
  row({ sku: SYR, name: `Syringe ${stamp}`, category: "supply", quantity: "1000" }),                                      // 3 new, no lot/expiry
  row({ sku: MORPH, name: `Morphine ${stamp}`, unit: "ampoules", schedule: "S6", lot: "MP5521", expiry: future(500), quantity: "50" }), // 4 new scheduled
  row({ sku: `AMXO${stamp}`, name: "typo", lot: "AX2390", expiry: future(300), quantity: "120" }),                         // 5 similar sku
  row({ sku: existingCode, lot: "AX2388", expiry: future(300), quantity: "30" }),                                         // 6 duplicate lot
  row({ sku: existingCode, lot: "AX9999", expiry: "2020-01-31", quantity: "10" }),                                        // 7 expired
  row({ sku: existingCode, lot: "AX7777", expiry: future(300), quantity: "ten" }),                                        // 8 bad quantity
];
const first = expectStatus("check the file", await checkFile(file, { supplierId: medSupply.body.id, invoiceNumber: `INV-${stamp}` }), 200);
const rows = first.body.rows;
check("row 1 is a restock", rows[0].status === "RESTOCK" && rows[0].productCode === existingCode, JSON.stringify(rows[0]));
check("row 2 creates Ibuprofen", rows[1].status === "NEW_PRODUCT" && rows[1].productName === `Ibuprofen ${stamp}`);
check("row 3 (supply, no lot or expiry) is a new product", rows[2].status === "NEW_PRODUCT" && rows[2].lot === "N/A", JSON.stringify(rows[2]));
check("row 4 is new and flagged for the scheduled register", rows[3].status === "NEW_PRODUCT" && rows[3].scheduled === true);
check("row 5 typo is held back with the close match suggested", rows[4].problem === "SIMILAR_SKU" && rows[4].suggestion === existingCode, JSON.stringify(rows[4]));
check("row 6 duplicate lot flagged", rows[5].problem === "DUPLICATE_LOT");
check("row 7 expired flagged", rows[6].problem === "EXPIRED");
check("row 8 bad quantity flagged", rows[7].problem === "BAD_QUANTITY");
check("summary counts are right", first.body.summary.total === 8 && first.body.summary.ready === 4 && first.body.summary.problems === 4 && first.body.summary.newProducts === 3 && first.body.summary.units === 1790 && first.body.summary.scheduledRows === 1, JSON.stringify(first.body.summary));
check("rows inherit the file-level supplier and invoice", rows[0].supplierName?.includes("Medsupply") && rows[0].invoice === `INV-${stamp}`);
check("check changed nothing (no stock, no new product)", (await onShelf(existingCode)) === 0 && !(await stockOf(NEWP)));

console.log("\n== Run refuses a file with unresolved rows");
const blocked = await runFile(file, { supplierId: medSupply.body.id });
check("import with problem rows is refused (422) and saves nothing", blocked.status === 422 && !(await stockOf(NEWP)) && (await onShelf(existingCode)) === 0, `(got ${blocked.status}: ${JSON.stringify(blocked.body)})`);

console.log("\n== Decisions fix rows, then the import goes through as one unit");
const decided = [
  file[0],
  { ...file[1], supplier: `Pharmadist${stamp} Trading`, invoice: `INV-B-${stamp}` },                   // different supplier + invoice -> its own receipt
  file[2], file[3],
  { ...file[4], sku: existingCode, lot: "AX2390" },                                                        // "use the suggested SKU"
];
const rechecked = await checkFile(decided, { supplierId: medSupply.body.id, invoiceNumber: `INV-${stamp}` });
check("after the decisions every row is ready", rechecked.body.allOk === true, JSON.stringify(rechecked.body.rows.filter((r) => r.problem)));
const ran = expectStatus("import", await runFile(decided, { supplierId: medSupply.body.id, invoiceNumber: `INV-${stamp}` }), 201);
check("result: 5 rows, 3 products created, 2 receipts (two invoices), 1910 units", ran.body.rowsImported === 5 && ran.body.productsCreated === 3 && ran.body.receiptsCreated === 2 && ran.body.unitsReceived === 1910 && ran.body.scheduledRows === 1, JSON.stringify(ran.body));
check("existing product: 240 + 120 on the shelf", (await onShelf(existingCode)) === 360, `(got ${await onShelf(existingCode)})`);
check("new products have exactly their imported stock", (await onShelf(NEWP)) === 500 && (await onShelf(SYR)) === 1000 && (await onShelf(MORPH)) === 50);
const receipts = await api("GET", `/receipts?facilityId=${facilityId}&q=${stamp}`);
const invoices = receipts.body.items.map((r) => r.invoiceNumber).sort();
check("two receipts exist, one per invoice, tagged as a CSV import", receipts.body.items.length === 2 && invoices[0] === `INV-${stamp}` && invoices[1] === `INV-B-${stamp}`, JSON.stringify(receipts.body.items?.map((r) => [r.invoiceNumber, r.supplierName, r.sourceReference])));
check("the second receipt went to the second supplier", receipts.body.items.find((r) => r.invoiceNumber === `INV-B-${stamp}`)?.supplierName?.includes("Pharmadist"));
const morphineId = sql(`select id from demo_clinic.pharmacy_products where code = '${MORPH}'`);
const registerRows = sql(`select count(*) from demo_clinic.pharmacy_schedule_register_entries where product_id = '${morphineId}'`);
check("the scheduled medicine entered the register on its own", Number(registerRows) === 1, `(register rows: ${registerRows})`);
const ibuProduct = sql(`select batch_tracked::text || ',' || expiry_tracked::text from demo_clinic.pharmacy_products where code = '${NEWP}'`);
const synProduct = sql(`select batch_tracked::text || ',' || expiry_tracked::text from demo_clinic.pharmacy_products where code = '${SYR}'`);
check("tracking was inferred from the file (lot+expiry vs neither)", ibuProduct === "true,true" && synProduct === "false,false", `(${ibuProduct} / ${synProduct})`);

console.log("\n== Re-importing the same invoice warns");
const again = await checkFile([row({ sku: existingCode, lot: "AX5555", expiry: future(300), quantity: "5" })], { supplierId: medSupply.body.id, invoiceNumber: `INV-${stamp}` });
check("duplicate invoice warning is shown, row still importable", again.body.rows[0].status === "RESTOCK" && /already received/.test(again.body.rows[0].warning ?? ""), JSON.stringify(again.body.rows[0]));

console.log("\n== Supplier column");
const bySupplier = await checkFile([
  row({ sku: existingCode, lot: "S1", expiry: future(300), quantity: "1", supplier: `medsupply${stamp} wholesalers (pty) ltd` }),
  row({ sku: existingCode, lot: "S2", expiry: future(300), quantity: "1", supplier: `Medsupply${stamp} Wholesaler` }),
  row({ sku: existingCode, lot: "S3", expiry: future(300), quantity: "1", supplier: `Nobody Imports ${stamp}` }),
]);
check("a supplier written differently still matches", bySupplier.body.rows[0].status === "RESTOCK" && bySupplier.body.rows[0].supplierName?.includes("Medsupply"));
check("a near-miss supplier is suggested, never silently created", bySupplier.body.rows[1].problem === "SIMILAR_SUPPLIER" && bySupplier.body.rows[1].suggestion?.includes("Medsupply"), JSON.stringify(bySupplier.body.rows[1]));
check("an unknown supplier is held back", bySupplier.body.rows[2].problem === "UNKNOWN_SUPPLIER");

console.log("\n== Products only (rows without a quantity)");
const CAT = `CET${stamp}`, GLV = `GLV${stamp}`;
const catalogueFile = [
  row({ sku: CAT, name: `Cetirizine ${stamp}`, unit: "tablet", packSize: "30" }),
  row({ sku: GLV, name: `Gloves ${stamp}`, category: "supply", unit: "box" }),
  row({ sku: existingCode }),
];
const catChecked = await checkFile(catalogueFile);
check("no-quantity rows for new SKUs are new products with nothing to receive", catChecked.body.rows[0].status === "NEW_PRODUCT" && catChecked.body.rows[0].quantity === 0 && catChecked.body.rows[1].status === "NEW_PRODUCT");
check("a no-quantity row for a product that exists is pointed out", catChecked.body.rows[2].problem === "ALREADY_IN_CATALOGUE", JSON.stringify(catChecked.body.rows[2]));
const catRan = expectStatus("import the catalogue rows", await runFile(catalogueFile.slice(0, 2)), 201);
check("2 products created, no receipt, no stock", catRan.body.productsCreated === 2 && catRan.body.receiptsCreated === 0 && catRan.body.unitsReceived === 0, JSON.stringify(catRan.body));
check("the products exist and are active with zero stock", sql(`select count(*) from demo_clinic.pharmacy_products where code in ('${CAT}','${GLV}') and active`) === "2" && (await onShelf(CAT)) === 0);
check("medicine defaults to lot and expiry tracking, supply does not", sql(`select batch_tracked::text||expiry_tracked::text from demo_clinic.pharmacy_products where code='${CAT}'`) === "truetrue" && sql(`select batch_tracked::text||expiry_tracked::text from demo_clinic.pharmacy_products where code='${GLV}'`) === "falsefalse");
const lateStock = expectStatus("stock can then be imported for the catalogue product", await runFile([row({ sku: CAT, lot: "CT1", expiry: future(300), quantity: "60" })]), 201);
check("and lands on the shelf", (await onShelf(CAT)) === 60 && lateStock.body.productsCreated === 0);
expectStatus("undo that restock", await api("POST", `/import/${lateStock.body.batchId}/undo`), 200);
expectStatus("undo the catalogue import", await api("POST", `/import/${catRan.body.batchId}/undo`), 200);
check("catalogue products are archived by the undo", sql(`select count(*) from demo_clinic.pharmacy_products where code in ('${CAT}','${GLV}') and active`) === "0");

console.log("\n== Recent imports and undo");
const recent = await api("GET", `/import/recent?facilityId=${facilityId}`);
const batch = recent.body.items.find((b) => b.id === ran.body.batchId);
check("the import is listed and undoable for 24 hours", batch?.canUndo === true && batch.status === "ACTIVE" && batch.createdByName, JSON.stringify(batch));

// Use one unit of the new product so undo has to refuse, then restore it.
const ibuBatches = await api("GET", `/products/${sql(`select id from demo_clinic.pharmacy_products where code = '${NEWP}'`)}/batches`);
const ibuLot = ibuBatches.body.items.find((b) => b.lotNumber === "IB4410");
const used = expectStatus("someone removes 10 Ibuprofen afterwards", await api("POST", "/adjustments", { body: { facilityId, productId: ibuLot.productId ?? sql(`select id from demo_clinic.pharmacy_products where code = '${NEWP}'`), batchId: ibuLot.batchId, mode: "REMOVE", quantity: 10, reason: "DAMAGED" }, headers: { "Idempotency-Key": newKey() } }), 201);
const refused = await api("POST", `/import/${ran.body.batchId}/undo`);
check("undo refuses once imported stock has been used (409)", refused.status === 409, `(got ${refused.status}: ${JSON.stringify(refused.body)})`);
check("the refused undo changed nothing (all stock and products intact)", (await onShelf(existingCode)) === 360 && (await onShelf(NEWP)) === 490 && (await onShelf(SYR)) === 1000 && (await onShelf(MORPH)) === 50);
expectStatus("put the 10 back", await api("POST", "/adjustments", { body: { facilityId, productId: ibuLot.productId ?? sql(`select id from demo_clinic.pharmacy_products where code = '${NEWP}'`), batchId: ibuLot.batchId, mode: "ADD", quantity: 10, reason: "FOUND_IN_COUNT" }, headers: { "Idempotency-Key": newKey() } }), 201);

const undone = expectStatus("undo the whole import", await api("POST", `/import/${ran.body.batchId}/undo`), 200);
check("import is marked UNDONE and can no longer be undone", undone.body.status === "UNDONE" && undone.body.canUndo === false, JSON.stringify(undone.body));
check("all imported stock is off the shelf", (await onShelf(existingCode)) === 0 && (await onShelf(NEWP)) === 0 && (await onShelf(SYR)) === 0 && (await onShelf(MORPH)) === 0);
const stillActive = sql(`select count(*) from demo_clinic.pharmacy_products where code in ('${NEWP}','${SYR}','${MORPH}') and active`);
const stillActiveByFlag = stillActive;
check("the three products the import created are archived, the existing one is untouched", Number(stillActiveByFlag) === 0 && sql(`select count(*) from demo_clinic.pharmacy_products where code = '${existingCode}' and active`) === "1", `(active new products: ${stillActiveByFlag})`);
const receiptsAfter = await api("GET", `/receipts?facilityId=${facilityId}&q=${stamp}`);
check("both receipts show as reversed", receiptsAfter.body.items.length === 2 && receiptsAfter.body.items.every((r) => r.status === "REVERSED"), JSON.stringify(receiptsAfter.body.items?.map((r) => r.status)));
const registerAfter = await api("GET", `/schedule-register?facilityId=${facilityId}&productId=${morphineId}`);
check("the scheduled register balance is back to 0 and its history is kept", registerAfter.body.currentBalance === 0 && registerAfter.body.items.length >= 2, JSON.stringify(registerAfter.body).slice(0, 300));
const twice = await api("POST", `/import/${ran.body.batchId}/undo`);
check("undoing twice is refused (409)", twice.status === 409, `(got ${twice.status})`);
const afterRecent = (await api("GET", `/import/recent?facilityId=${facilityId}`)).body.items.find((b) => b.id === ran.body.batchId);
check("recent list shows it as UNDONE", afterRecent.status === "UNDONE" && afterRecent.undoneAt);

console.log("\n== Undo window");
const second = expectStatus("import again (fresh sku)", await runFile([row({ sku: `WIN${stamp}`, name: `Window test ${stamp}`, quantity: "7" })]), 201);
sql(`update demo_clinic.pharmacy_import_batches set created_at = now() - interval '25 hours' where id = '${second.body.batchId}'`);
const late = await api("POST", `/import/${second.body.batchId}/undo`);
check("after 24 hours undo is refused (409) and stock stays", late.status === 409 && (await onShelf(`WIN${stamp}`)) === 7, `(got ${late.status}: ${JSON.stringify(late.body)})`);

console.log("\n== Safety");
const nobody = await call("POST", "/api/v1/pharmacy/import/check", { body: { rows: [row({ sku: "X", quantity: "1" })] } });
check("no login, no import (refused)", nobody.status === 401 || nobody.status === 403, `(got ${nobody.status})`);
const empty = await api("POST", "/import/check", { body: { rows: [] } });
check("an empty file is rejected (400)", empty.status === 400, `(got ${empty.status})`);
const unknownBatch = await api("POST", `/import/${"00000000-0000-0000-0000-000000000000"}/undo`);
check("undoing an import that does not exist is 404", unknownBatch.status === 404, `(got ${unknownBatch.status})`);

summary();
