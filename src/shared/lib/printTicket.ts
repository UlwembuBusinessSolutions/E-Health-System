import { getQueueToken, type QueueEntry } from "@/shared/api/queue";
import { getFacilities } from "@/shared/api/facilities";
import { VISIT_REASON_LABEL } from "@/shared/lib/queueStreams";
import { listServiceStreams } from "@/shared/api/serviceStreams";
import { streamName } from "@/shared/lib/useServiceStreams";

// RECQ-US-003 — prints a queue ticket (80mm thermal roll, or any printer).
//
// The ticket is built here and printed from a hidden frame inside the page the
// receptionist is already on. It used to open a small popup window that
// printed itself, but that popup had to share the main tab's process (to
// inherit the sign-in from sessionStorage), and a print dialog blocks its
// whole process: the reception screen froze for as long as the dialog was
// open, and the dialog was easily hidden behind it. Now the dialog opens over
// the current screen and nothing else is left frozen.
//
// Fetches the token fresh, so a reprint always shows its current state.
export async function printQueueTicket(tokenId: string): Promise<void> {
  const [entry, facilities, streams] = await Promise.all([
    getQueueToken(tokenId),
    getFacilities(),
    listServiceStreams().catch(() => []),
  ]);
  const facilityName = facilities.find((facility) => facility.id === entry.token.facilityId)?.name ?? "Queue ticket";
  printHtml(ticketHtml(entry, facilityName, streamName(streams, entry.token.serviceStream)));
}

const escape = (value: string) =>
  value.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c] as string);

export function ticketHtml(entry: QueueEntry, facilityName: string, streamLabel: string): string {
  const token = entry.token;
  const line = token.tokenType === "PHARMACY" ? "Pharmacy" : `${streamLabel} (${token.tokenPrefix})`;
  const issued = new Date(token.issuedAt).toLocaleString("en-ZA", { dateStyle: "medium", timeStyle: "short" });
  const badge =
    token.priority === "EMERGENCY" ? "Emergency" : token.priority === "PRIORITY" ? "Priority" : null;
  const rows: Array<[string, string, boolean?]> = [
    ["Patient", entry.patientName],
    ["MPI", entry.patientMpi ?? "Not registered", true],
    ...(entry.visitNumber ? ([["Visit no.", entry.visitNumber, true]] as Array<[string, string, boolean]>) : []),
    ...(entry.intake ? ([["Reason", VISIT_REASON_LABEL[entry.intake.visitReason]]] as Array<[string, string]>) : []),
    ["Issued", issued],
  ];
  return `<!doctype html>
<html><head><meta charset="utf-8"><title>Ticket ${escape(token.tokenCode)}</title>
<style>
  @page { size: 80mm auto; margin: 4mm; }
  * { box-sizing: border-box; }
  html, body { margin: 0; padding: 0; background: #fff; color: #000; }
  body { font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; width: 72mm; }
  .head { text-align: center; padding-bottom: 3mm; border-bottom: 1px dashed rgba(0,0,0,.35); }
  .clinic { font-size: 11px; font-weight: 600; letter-spacing: .05em; text-transform: uppercase; color: rgba(0,0,0,.7); }
  .code { font-family: ui-monospace, "Cascadia Mono", Consolas, monospace; font-size: 50px; font-weight: 700; line-height: 1; margin: 2mm 0 1mm; }
  .line { font-size: 12px; font-weight: 600; }
  .badge { display: inline-block; margin-top: 2mm; padding: 1px 10px; border-radius: 999px; background: #000; color: #fff; font-size: 10.5px; font-weight: 700; letter-spacing: .05em; text-transform: uppercase; }
  dl { margin: 3mm 0 0; font-size: 12.5px; }
  .row { display: flex; justify-content: space-between; gap: 3mm; margin-bottom: 1.5mm; }
  dt { color: rgba(0,0,0,.6); }
  dd { margin: 0; font-weight: 500; text-align: right; }
  .mono { font-family: ui-monospace, "Cascadia Mono", Consolas, monospace; }
  .register { margin-top: 3mm; border: 2px solid #000; padding: 1.5mm 2mm; text-align: center; font-size: 12px; font-weight: 700; text-transform: uppercase; }
  .foot { margin-top: 4mm; padding-top: 3mm; border-top: 1px dashed rgba(0,0,0,.35); text-align: center; font-size: 11px; color: rgba(0,0,0,.6); }
</style></head>
<body>
  <div class="head">
    <div class="clinic">${escape(facilityName)}</div>
    <div class="code">${escape(token.tokenCode)}</div>
    <div class="line">${escape(line)}</div>
    ${badge ? `<div class="badge">${badge}</div>` : ""}
  </div>
  <dl>
    ${rows
      .map(([label, value, mono]) => `<div class="row"><dt>${label}</dt><dd${mono ? ' class="mono"' : ""}>${escape(value)}</dd></div>`)
      .join("\n    ")}
  </dl>
  ${
    token.awaitingRegistration
      ? `<div class="register">${
          entry.intake?.toPharmacy
            ? "Collecting medicine — please register at the registration desk first, then go to the pharmacy"
            : "Not registered — please go to the registration desk first"
        }</div>`
      : ""
  }
  <div class="foot">Please wait to be called. Keep this ticket until your visit is complete.</div>
</body></html>`;
}

// Prints a standalone HTML document from an off-screen frame and removes the
// frame afterwards. The frame is sized like the ticket (not 0x0) so the
// browser lays it out at a real width before printing.
function printHtml(html: string): void {
  const frame = document.createElement("iframe");
  frame.setAttribute("aria-hidden", "true");
  frame.setAttribute("data-print-frame", "ticket");
  frame.tabIndex = -1;
  Object.assign(frame.style, {
    position: "fixed",
    left: "-10000px",
    top: "0",
    width: "80mm",
    height: "200mm",
    border: "0",
  });
  let removed = false;
  const remove = () => {
    if (removed) return;
    removed = true;
    frame.remove();
  };
  frame.onload = () => {
    const win = frame.contentWindow;
    if (!win) return remove();
    win.focus();
    win.print();
    // Chrome, Edge and Safari only return from print() once the dialog is
    // closed, and Firefox prints from its own copy of the page, so the frame
    // isn't needed any more ("afterprint" isn't fired everywhere, so it can't
    // be relied on to clean up).
    setTimeout(remove, 1000);
  };
  frame.srcdoc = html;
  document.body.appendChild(frame);
}
