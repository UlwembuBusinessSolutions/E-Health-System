// Run from any directory: node Docs/email-previews/generate.cjs
// Reads the actual Java HTML components and message expressions; uses fictional data only.
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '../..');
const source = fs.readFileSync(path.join(root, 'Backend/src/main/java/co/ehealth/platform/core/notification/EmailHtmlTemplate.java'), 'utf8');
const service = fs.readFileSync(path.join(root, 'Backend/src/main/java/co/ehealth/platform/core/notification/EmailService.java'), 'utf8');
const constants = Object.fromEntries([...source.matchAll(/private static final String (\w+) = "([^"]*)";/g)].map(m => [m[1], m[2]]));
const blocks = [...source.matchAll(/"""\s*\n([\s\S]*?)"""\.formatted\(/g)].map(m => m[1].replace(/^ {16}/gm, ''));
if (blocks.length !== 10) throw Error('HTML component structure changed; update the preview generator.');
function format(template, ...args) {
  let i = 0;
  return template.replace(/%%|%(?:(\d+)\$)?s/g, (match, position) => match === '%%' ? '%' : String(args[position ? Number(position) - 1 : i++]));
}
const c = constants;
const esc = value => String(value ?? '').replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;');
const accent = value => value === 'SUCCESS' ? c.SUCCESS_500 : c.BRAND_500;
const shell = (a, body, footer) => format(blocks[0], c.SURFACE, c.FONT_SANS, c.SURFACE_RAISED, c.BORDER, accent(a), 'ulwembuLogo', body, footer);
const kicker = (a, label) => format(blocks[1], a === 'SUCCESS' ? c.SUCCESS_600 : c.BRAND_600, label);
const greeting = html => format(blocks[2], c.INK_900, html);
const lead = html => format(blocks[3], c.INK_900, html);
const muted = html => format(blocks[4], c.TEXT_SECONDARY, html);
const InfoRow = (label, value) => ({ label, value });
const infoBox = (title, rows) => format(blocks[6], c.SURFACE_SUNKEN, c.BORDER, c.TEXT_SECONDARY, title,
  rows.map((row, i) => format(blocks[5], i ? '7px' : '0', i ? '1px solid ' + c.BORDER : 'none', c.TEXT_SECONDARY, row.label, c.FONT_MONO, c.INK_900, row.value)).join(''));
const codeBox = (code, expiry) => format(blocks[7], c.BRAND_50, c.BRAND_300, c.BRAND_600, c.FONT_MONO, c.BRAND_700, code, c.AMBER_600, expiry);
const ctaButton = (a, href, label) => format(blocks[8], accent(a), esc(href), accent(a), c.FONT_SANS, accent(a), esc(label));
const footer = audience => {
  const product = audience === 'PLATFORM' ? 'the Ulwembu Platform Console' : 'the Ulwembu Healthcare Management System';
  const unexpected = source.match(new RegExp('case ' + audience + ' -> "([^"]*)";'))[1];
  return format(blocks[9], c.TEXT_SECONDARY, product, unexpected, c.TEXT_SECONDARY);
};
const context = {shell, kicker, greeting, lead, muted, InfoRow, infoBox, codeBox, ctaButton, footer, esc,
  Accent: {BRAND: 'BRAND', SUCCESS: 'SUCCESS'}, FooterAudience: {STAFF: 'STAFF', PLATFORM: 'PLATFORM', PATIENT: 'PATIENT'},
  List: {of: (...rows) => rows}, firstName: 'Thandi', toEmail: 'thandi.mokoena@example.com',
  organizationDisplayName: 'Ubuntu Health', organizationSlug: 'ubuntu-health', employeeNumber: 'EMP-0042',
  temporaryPassword: 'Demo-Only!482', frontendBaseUrl: 'https://example.com', code: '482916', codeTtlMinutes: 15,
  destinationOrganizationDisplayName: 'Ubuntu Health', destinationFacilityName: 'Rosebank Clinic', newMpiNumber: 'MPI-2026-001284'};
const logo = 'data:image/png;base64,' + fs.readFileSync(path.join(root, 'Backend/src/main/resources/email/ulwembu-logo.png')).toString('base64');
const methods = [...service.matchAll(/public void (send\w+Email)\([\s\S]*?String subject = ([^;]+);[\s\S]*?String html = ([\s\S]*?);\s*send\(toEmail/g)];
if (methods.length !== 7) throw Error('Expected seven email templates.');
// These expressions are trusted repository source, never user input.
const evaluate = expression => Function(...Object.keys(context), 'return (' + expression.replaceAll('new InfoRow(', 'InfoRow(') + ');')(...Object.values(context));
const emails = methods.map((m, i) => {
  const html = evaluate(m[3]).replace('cid:ulwembuLogo', logo);
  const filename = `${i + 1}-${m[1].replace(/^send|Email$/g, '')}.html`;
  fs.writeFileSync(path.join(__dirname, filename), html);
  return {subject: evaluate(m[2]), html, filename};
});
const gallery = `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Ulwembu email previews</title>
<style>*{box-sizing:border-box}body{margin:0;background:#eceeec;color:#171916;font:15px 'Segoe UI',Arial,sans-serif}header{padding:24px 32px;background:white;border-bottom:1px solid #dfe2dd}h1{font-size:24px;margin:0 0 8px}p{color:#636a62;margin:0;line-height:1.6}.layout{display:grid;grid-template-columns:290px minmax(0,1fr);gap:24px;padding:24px}nav{display:flex;flex-direction:column;gap:8px}button{font:inherit;cursor:pointer;border:1px solid #dfe2dd;background:white;color:#171916;border-radius:8px;padding:12px;text-align:left;line-height:1.5}button[aria-pressed=true]{background:#185950;color:white;border-color:#185950}.toolbar{display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin:16px 0}.toolbar button{padding:8px 16px}a{color:#185950}h2{font-size:18px;margin:0;line-height:1.5}iframe{display:block;width:100%;border:0;min-height:1100px;background:#f4f5f3;margin:auto}.frame{overflow:auto;border:1px solid #dfe2dd;border-radius:10px;background:#dfe2dd}.mobile iframe{width:375px}.mobile{max-width:377px;margin:auto}@media(max-width:800px){.layout{grid-template-columns:1fr;padding:16px}header{padding:24px 16px}nav{display:grid;grid-template-columns:repeat(2,minmax(0,1fr))}}</style></head>
<body><header><h1>Ulwembu email previews</h1><p>Seven notification templates · Fictional sample data · Browser preview</p></header><div class="layout"><nav aria-label="Email templates" id="templates"></nav><main><h2 id="subject"></h2><div class="toolbar"><button id="desktop" aria-pressed="true">Desktop</button><button id="mobile" aria-pressed="false">Mobile · 375px</button><a id="standalone" target="_blank">Open email separately</a></div><div class="frame" id="frame"><iframe id="email" title="Selected email preview" sandbox="allow-same-origin"></iframe></div></main></div>
<script>const emails=${JSON.stringify(emails).replaceAll('<', '\\u003c')};
const labels=['Admin account created','Staff account created','Platform operator created','Password reset code','Platform password reset','Staff password reset','Patient record migrated'];
const nav=document.getElementById('templates'), preview=document.getElementById('email');
function select(i){document.getElementById('subject').textContent=emails[i].subject;preview.srcdoc=emails[i].html;document.getElementById('standalone').href=emails[i].filename;[...nav.children].forEach((b,j)=>b.setAttribute('aria-pressed',i===j))}
labels.forEach((label,i)=>{const b=document.createElement('button');b.textContent=(i+1)+'. '+label;b.onclick=()=>select(i);nav.append(b)});
preview.onload=()=>{preview.style.height=preview.contentDocument.documentElement.scrollHeight+'px'};
['desktop','mobile'].forEach(mode=>document.getElementById(mode).onclick=()=>{document.getElementById('frame').classList.toggle('mobile',mode==='mobile');['desktop','mobile'].forEach(id=>document.getElementById(id).setAttribute('aria-pressed',id===mode));setTimeout(()=>{preview.style.height='1100px';preview.style.height=preview.contentDocument.documentElement.scrollHeight+'px'},50)});select(0);</script></body></html>`;
fs.writeFileSync(path.join(__dirname, 'index.html'), gallery);
console.log(`Generated ${emails.length} emails and gallery: ${path.join(__dirname, 'index.html')}`);
