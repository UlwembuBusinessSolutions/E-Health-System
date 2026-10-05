// Drives real interactions in the browser against the real backend and checks the result via the API.
import { readFileSync, mkdirSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { call, check, summary } from "./lib.mjs";
const { chromium } = await import(process.env.PLAYWRIGHT_MODULE ?? "playwright");
const { p1, facilityId } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));

const browser = await chromium.launch({ headless: true });
const context = await browser.newContext({ viewport: { width: 1280, height: 900 } });
await context.addInitScript(([token]) => { sessionStorage.setItem("ulwembu.tenantToken", token); sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic"); }, [p1.token]);
const page = await context.newPage();
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));

const stockOf = async (q) => (await call("GET", `/api/v1/pharmacy/stock?facilityId=${facilityId}&q=${encodeURIComponent(q)}`, { token: p1.token })).body.items;

console.log("\n== UI: adjust stock");
const before = (await stockOf("Counted item"))[0];
await page.goto(`${process.env.WEB_BASE ?? "http://localhost:5174"}/app/pharmacy/stock?facilityId=${facilityId}`, { waitUntil: "networkidle" });
await page.getByRole("searchbox").or(page.getByPlaceholder(/search/i)).first().fill(before.displayName);
await page.waitForTimeout(900);
await page.getByRole("button", { name: new RegExp(`Adjust.*${before.displayName}`) }).first().click();
await page.waitForTimeout(500);
mkdirSync(new URL("./screenshots/", import.meta.url), { recursive: true });
await page.screenshot({ path: fileURLToPath(new URL("./screenshots/adjust-dialog.png", import.meta.url)) });
const dialog = page.getByRole("dialog");
await dialog.getByRole("button", { name: /CNT-1/ }).click();
const qty = dialog.getByRole("spinbutton").or(dialog.locator("input[inputmode=numeric]")).first();
await qty.fill("5");
await dialog.getByLabel(/^Damaged/).check({ force: true });
const submit = dialog.getByRole("button", { name: /^Remove (stock|5)/ }).last();
check("submit button is enabled once lot, quantity and reason are set", await submit.isEnabled());
await submit.click();
await page.waitForTimeout(1500);
check("dialog closes after a successful adjustment", (await page.getByRole("dialog").count()) === 0);
const after = (await stockOf("Counted item"))[0];
check("backend balance dropped by exactly 5", after.available === before.available - 5, JSON.stringify({ before: before.available, after: after.available }));
await page.waitForTimeout(500);
const rowText = await page.locator("tbody, [role=table]").first().innerText().catch(() => "");
check("the table on screen shows the new balance", rowText.includes(String(after.available)), rowText.slice(0, 160));
check("no JavaScript errors on the page", errors.length === 0, errors.join(" | "));
await browser.close();
summary();
