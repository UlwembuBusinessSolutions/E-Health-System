// Opens every pharmacy page in a real browser against the real backend, at phone and desktop widths.
// Reports console errors, failed API calls and horizontal overflow, and saves screenshots.
import { readFileSync, mkdirSync } from "node:fs";
const { chromium } = await import(process.env.PLAYWRIGHT_MODULE ?? "playwright");

const { p1, facilityId } = JSON.parse(readFileSync(new URL("./state.json", import.meta.url), "utf8"));
const outDir = new URL("./screenshots/", import.meta.url);
mkdirSync(outDir, { recursive: true });

const routes = [
  ["dispensing", "/app/pharmacy"], ["stock", "/app/pharmacy/stock"], ["add-product", "/app/pharmacy/products/new"],
  ["receive", "/app/pharmacy/receive"], ["suppliers", "/app/pharmacy/suppliers"], ["reorder", "/app/pharmacy/reorder"],
  ["ledger", "/app/pharmacy/ledger"], ["counts", "/app/pharmacy/counts"], ["register", "/app/pharmacy/register"],
  ["opening-stock", "/app/pharmacy/opening-stock"], ["import", "/app/pharmacy/import"],
];
const sizes = [["phone", 390, 844], ["desktop", 1280, 900]];

const browser = await chromium.launch({ headless: true });
let problems = 0;
for (const [sizeName, width, height] of sizes) {
  const context = await browser.newContext({ viewport: { width, height } });
  await context.addInitScript(([token]) => {
    sessionStorage.setItem("ulwembu.tenantToken", token);
    sessionStorage.setItem("ulwembu.tenantSlug", "demo-clinic");
  }, [p1.token]);
  for (const [name, path] of routes) {
    const page = await context.newPage();
    const errors = [], failed = [];
    page.on("console", (m) => { if (m.type() === "error") errors.push(m.text().slice(0, 160)); });
    page.on("pageerror", (e) => errors.push("pageerror: " + e.message.slice(0, 160)));
    page.on("response", (r) => { if (r.url().includes(":8095") && r.status() >= 400) failed.push(`${r.status()} ${new URL(r.url()).pathname}`); });
    await page.goto(`${process.env.WEB_BASE ?? "http://localhost:5174"}${path}${path.includes("?") ? "&" : "?"}facilityId=${facilityId}`, { waitUntil: "networkidle" }).catch(() => {});
    await page.waitForTimeout(600);
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    const heading = await page.evaluate(() => document.querySelector("h1")?.textContent?.trim() ?? "(no h1)");
    const blank = await page.evaluate(() => (document.body.innerText || "").trim().length < 40);
    await page.screenshot({ path: new URL(`${name}-${sizeName}.png`, outDir).pathname.replace(/^\/([A-Za-z]:)/, "$1"), fullPage: false });
    const flags = [overflow > 1 ? `H-OVERFLOW ${overflow}px` : "", blank ? "BLANK" : "", failed.length ? `API ${failed.join(", ")}` : "", errors.length ? `ERR ${errors[0]}` : ""].filter(Boolean);
    if (flags.length) problems += 1;
    console.log(`${flags.length ? "ISSUE" : "ok   "} ${sizeName.padEnd(7)} ${name.padEnd(14)} h1="${heading}" ${flags.join(" | ")}`);
    await page.close();
  }
  await context.close();
}
await browser.close();
console.log(`\n${problems} page/size combinations with issues`);
