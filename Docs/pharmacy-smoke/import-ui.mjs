// Drives the CSV import screens in a real browser against the real backend:
// upload a file with differently named columns, check the column guesses, fix problem rows
// with one click, import, download the left-out rows, then undo - verifying each result via the API.
import { readFileSync, writeFileSync, mkdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { call, check, expectStatus, summary } from "./lib.mjs";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE ?? "playwright");
const { facilityId, p1 } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const token = p1.token;
const api = (method, path, opts = {}) => call(method, `/api/v1/pharmacy${path}`, { token, ...opts });
const stamp = Date.now().toString().slice(-6);
const future = (days) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 10);
const WEB = process.env.WEB_BASE ?? "http://localhost:5174";
const shots = fileURLToPath(new URL("./screenshots/", import.meta.url));
mkdirSync(shots, { recursive: true });

const existing = `AMOX${stamp}`, brandNew = `IBU${stamp}`, typo = `AMXO${stamp}`, old = `CET${stamp}`;
expectStatus("seed an existing product", await api("POST", "/products", { body: { code: existing, displayName: `Amoxicillin ${stamp}`, category: "MEDICINE", baseUnit: "CAPSULE", batchTracked: true, expiryTracked: true, facilityId } }), 201);
const onShelf = async (code) => (await api("GET", `/stock?facilityId=${facilityId}&q=${code}`)).body.items.find((r) => r.sku === code || r.code === code)?.available ?? 0;

// Headings the way a supplier's spreadsheet might name them, not the template's.
const csv = [
  "SKU,Item description,Batch no.,Exp,Qty received,Notes",
  `${existing},Amoxicillin caps,AX2388,${future(300)},240,box 1`,
  `${brandNew},Ibuprofen 400 mg tablets,IB4410,${future(400)},500,box 2`,
  `${typo},Amoxicillin caps,AX2390,${future(300)},120,box 3`,
  `${old},Cetirizine 10 mg,CT0912,2020-01-31,60,box 4`,
].join("\n");
const file = join(tmpdir(), `delivery-${stamp}.csv`);
writeFileSync(file, csv);

const browser = await chromium.launch({ headless: true });
const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, acceptDownloads: true });
await context.addInitScript(([tokenValue]) => {
  sessionStorage.setItem("ulwembu.tenantToken", tokenValue);
  sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic");
}, [token]);
const page = await context.newPage();
const errors = [];
page.on("pageerror", (error) => errors.push(error.message));
page.on("console", (message) => { if (message.type() === "error" && !/Failed to load resource/.test(message.text())) errors.push(message.text()); });

console.log("\n== Step 1: choose the file");
await page.goto(`${WEB}/app/pharmacy/import?facilityId=${facilityId}`, { waitUntil: "networkidle" });
check("page opens with the three kinds of file", (await page.getByText("Products and stock together").count()) > 0 && (await page.getByText("Products only").count()) > 0 && (await page.getByText("Stock only").count()) > 0);
const [download] = await Promise.all([page.waitForEvent("download"), page.getByRole("button", { name: "Template (.csv)" }).first().click()]);
check("the template downloads", download.suggestedFilename() === "products-and-stock-template.csv");
await page.locator("#import-file").setInputFiles(file);
await page.waitForTimeout(300);
check("rows are counted before reading", (await page.getByText("4 rows found").count()) === 1);
await page.screenshot({ path: `${shots}import-1-choose.png` });
await page.getByRole("button", { name: "Read my file" }).click();

console.log("\n== Step 2: columns are matched");
await page.getByRole("heading", { name: "We matched your columns" }).waitFor();
check("it recognises a products-and-stock file", (await page.getByText("Looks like: Products and stock together").count()) === 1);
const goesInto = async (heading) => page.getByLabel(`Field for ${heading}`).inputValue();
check("renamed headings are matched (Item description -> Product name, Batch no. -> Lot, Qty received -> Quantity)", (await goesInto("Item description")) === "name" && (await goesInto("Batch no.")) === "lot" && (await goesInto("Qty received")) === "quantity" && (await goesInto("Exp")) === "expiry");
check("an unknown column is left unused", (await goesInto("Notes")) === "");
await page.screenshot({ path: `${shots}import-2-match.png` });
await page.getByRole("button", { name: "Check my rows" }).click();

console.log("\n== Step 3: rows are checked and problem rows get decisions");
await page.getByText("rows are ready").waitFor();
check("2 of 4 rows are ready", (await page.getByText("2 of 4 rows are ready").count()) === 1);
check("the import button is disabled while problems remain", await page.getByRole("button", { name: /^Import \d+ rows?$/ }).isDisabled());
check("the typo is explained and a suggestion offered", (await page.getByText(new RegExp(`is very close`)).count()) >= 1 && (await page.getByRole("button", { name: `Use ${existing}` }).count()) === 1);
await page.screenshot({ path: `${shots}import-3-check.png` });
await page.getByRole("button", { name: `Use ${existing}` }).click();
await page.getByText("3 of 4 rows are ready").waitFor();
check("one click on the suggestion fixes the typo (3 of 4 ready)", true);
await page.getByRole("button", { name: "Skip row" }).click();
await page.getByText("3 of 3 rows are ready").waitFor();
check("skipping the expired row leaves 3 of 3 ready", true);
check("the import button is now enabled and says 3 rows", await page.getByRole("button", { name: "Import 3 rows" }).isEnabled());
await page.screenshot({ path: `${shots}import-3-ready.png` });
check("nothing was saved by checking and fixing", (await onShelf(existing)) === 0 && (await onShelf(brandNew)) === 0);
await page.getByRole("button", { name: "Import 3 rows" }).click();

console.log("\n== Step 4: done");
await page.getByRole("heading", { name: "Imported 3 rows" }).waitFor();
check("stock landed: restock 240 + 120, new product 500", (await onShelf(existing)) === 360 && (await onShelf(brandNew)) === 500, `(existing ${await onShelf(existing)}, new ${await onShelf(brandNew)})`);
check("the summary says one product was created and one row left out", (await page.getByText(/1 new product created/).count()) === 1 && (await page.getByText(/1 row left out/).count()) === 1);
const [leftOut] = await Promise.all([page.waitForEvent("download"), page.getByRole("button", { name: "Download left-out rows (.csv)" }).click()]);
const leftOutText = readFileSync(await leftOut.path(), "utf8");
check("left-out rows file names the row and the reason", leftOutText.includes(old) && /expired|passed/i.test(leftOutText), leftOutText.slice(0, 200));
await page.screenshot({ path: `${shots}import-4-done.png` });

console.log("\n== Recent imports and undo");
await page.getByRole("button", { name: "Start another import" }).first().click();
await page.getByRole("heading", { name: "Recent imports" }).waitFor();
await page.getByRole("button", { name: "Undo", exact: true }).first().waitFor({ timeout: 8000 });
check("the import is listed with an Undo button", (await page.getByRole("button", { name: "Undo", exact: true }).count()) >= 1);
await page.getByRole("button", { name: "Undo", exact: true }).first().click();
await page.getByRole("dialog").getByRole("button", { name: "Undo import" }).click();
await page.waitForTimeout(1500);
check("after undo the stock is gone again", (await onShelf(existing)) === 0 && (await onShelf(brandNew)) === 0, `(existing ${await onShelf(existing)}, new ${await onShelf(brandNew)})`);
await page.screenshot({ path: `${shots}import-5-recent.png` });

console.log("\n== Phone width");
await page.setViewportSize({ width: 390, height: 844 });
await page.reload({ waitUntil: "networkidle" });
const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
check("no sideways scrolling on the choose screen at 390px", overflow <= 1, `(${overflow}px)`);
await page.locator("#import-file").setInputFiles(file);
await page.getByRole("button", { name: "Read my file" }).click();
await page.getByRole("heading", { name: "We matched your columns" }).waitFor();
check("no sideways scrolling on the match screen at 390px", (await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)) <= 1);
await page.getByRole("button", { name: "Check my rows" }).click();
await page.getByText("rows are ready").waitFor();
await page.waitForTimeout(400);
check("no sideways scrolling on the check screen at 390px", (await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)) <= 1);
await page.screenshot({ path: `${shots}import-6-phone.png` });

check("no JavaScript errors anywhere", errors.length === 0, errors.join(" | "));
await browser.close();
summary();
