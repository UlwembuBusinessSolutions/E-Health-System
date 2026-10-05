// The offline notice in a real browser: going offline opens a dialog, dismissing it leaves a bar,
// and coming back shows a confirmation and refreshes the page's data.
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { check, summary } from "./lib.mjs";

const { chromium } = await import(process.env.PLAYWRIGHT_MODULE ?? "playwright");
const { facilityId, p1 } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const WEB = process.env.WEB_BASE ?? "http://localhost:5174";
const shots = fileURLToPath(new URL("./screenshots/", import.meta.url));

const browser = await chromium.launch({ headless: true });
const context = await browser.newContext({ viewport: { width: 1280, height: 800 } });
await context.addInitScript(([token]) => { sessionStorage.setItem("ulwembu.tenantToken", token); sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic"); }, [p1.token]);
const page = await context.newPage();
const errors = [];
page.on("pageerror", (e) => errors.push(e.message));
await page.goto(`${WEB}/app/pharmacy/stock?facilityId=${facilityId}`, { waitUntil: "networkidle" });
check("nothing about connection is shown while online", (await page.getByText("You're offline").count()) === 0);

console.log("\n== Going offline");
let stockRequests = 0;
page.on("request", (r) => { if (r.url().includes("/pharmacy/stock")) stockRequests += 1; });
await context.setOffline(true);
await page.getByRole("dialog").getByText("You're offline").waitFor({ timeout: 5000 });
check("a dialog says the device is offline", true);
await page.screenshot({ path: `${shots}offline-1-dialog.png` });
await page.getByRole("button", { name: "Continue anyway" }).click();
await page.getByText("You're offline. Changes can't be saved.").waitFor();
check("dismissing it leaves a bar across the top", (await page.getByRole("dialog").count()) === 0);
await page.screenshot({ path: `${shots}offline-2-bar.png` });
await page.waitForTimeout(6500);
check("still offline after the automatic retries, the bar stays", (await page.getByText("You're offline. Changes can't be saved.").count()) === 1);

console.log("\n== Coming back");
stockRequests = 0;
await context.setOffline(false);
await page.getByText(/You're back online/).waitFor({ timeout: 10000 });
check("a green notice says the connection is back", true);
await page.screenshot({ path: `${shots}offline-3-restored.png` });
await page.waitForTimeout(1500);
check("the page's data was refreshed on reconnecting", stockRequests > 0, `(stock requests after reconnect: ${stockRequests})`);
check("the offline bar is gone", (await page.getByText("You're offline. Changes can't be saved.").count()) === 0);
await page.waitForTimeout(4500);
check("the confirmation clears itself", (await page.getByText(/You're back online/).count()) === 0);

console.log("\n== A second outage shows the dialog again");
await context.setOffline(true);
await page.getByRole("dialog").getByText("You're offline").waitFor({ timeout: 5000 });
check("the dialog reappears", true);
await page.getByRole("button", { name: "Try again" }).first().click();
await page.waitForTimeout(800);
check("Try again while still offline keeps the notice up", (await page.getByRole("dialog").count()) === 1);
await context.setOffline(false);
await page.getByText(/You're back online/).waitFor({ timeout: 10000 });
check("and restoring while the dialog is open closes it and confirms", (await page.getByRole("dialog").count()) === 0);

await page.setViewportSize({ width: 390, height: 844 });
await context.setOffline(true);
await page.getByRole("dialog").getByText("You're offline").waitFor({ timeout: 5000 });
check("the dialog fits a phone with no sideways scrolling", (await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)) <= 1);
await page.screenshot({ path: `${shots}offline-4-phone.png` });
await context.setOffline(false);
check("no JavaScript errors", errors.length === 0, errors.join(" | "));
await browser.close();
summary();
