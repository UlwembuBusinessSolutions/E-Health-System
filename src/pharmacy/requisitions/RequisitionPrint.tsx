import type { RequisitionDetail } from "@/shared/api/pharmacyRequisitions";
import { PrintArea } from "@/pharmacy/components/PrintArea";
import { formatDate, formatDateTime } from "@/pharmacy/lib/format";
import { PRIORITY_LABEL, formatRands, statusText } from "./requisitionLabels";

/**
 * The paper copy: the requisition, what was approved and issued per line, each
 * issue note's batches, and who requested, approved and issued it on which
 * dates (Tshwane's print stamps today's date as the approval date).
 */
export function RequisitionPrint({ requisition: r }: { requisition: RequisitionDetail }) {
  const issuedAnything = r.lines.some((l) => l.issued > 0);
  return (
    <PrintArea>
      <article className="text-[12px] text-black">
        <header className="mb-4 border-b border-black pb-2">
          <h1 className="text-[16px] font-bold">Requisition {r.number}</h1>
          <p>{r.clinicName} · store {r.storeName} · to {r.demander.name} ({r.demander.code})</p>
        </header>
        <dl className="mb-4 grid grid-cols-4 gap-2">
          <div><dt className="font-semibold">Status</dt><dd>{statusText(r.status, !!r.closeReason, issuedAnything)}</dd></div>
          <div><dt className="font-semibold">Priority</dt><dd>{PRIORITY_LABEL[r.priority]}</dd></div>
          <div><dt className="font-semibold">Required by</dt><dd>{formatDate(r.requiredBy)}</dd></div>
          <div><dt className="font-semibold">Cost centre</dt><dd>{r.costCentre ? `${r.costCentre.accountNumber} ${r.costCentre.name}` : "—"}</dd></div>
        </dl>
        <table className="mb-4 w-full border-collapse">
          <thead>
            <tr className="border-b border-black text-left">
              <th className="py-1">Product</th><th className="py-1 text-right">Requested</th><th className="py-1 text-right">Approved</th>
              <th className="py-1 text-right">Issued</th><th className="py-1 text-right">Value</th>
            </tr>
          </thead>
          <tbody>
            {r.lines.map((l) => (
              <tr key={l.id} className="border-b border-gray-300">
                <td className="py-1">{l.name}{l.approverNote ? ` — ${l.approverNote}` : ""}</td>
                <td className="py-1 text-right">{l.requested}</td>
                <td className="py-1 text-right">{l.approved ?? "—"}</td>
                <td className="py-1 text-right">{l.issued}{l.closed > 0 ? ` (${l.closed} closed)` : ""}</td>
                <td className="py-1 text-right">{formatRands(l.value)}</td>
              </tr>
            ))}
          </tbody>
          <tfoot><tr><td className="py-1 font-semibold" colSpan={4}>Total</td><td className="py-1 text-right font-semibold">{formatRands(r.value)}</td></tr></tfoot>
        </table>
        {r.issues.map((issue) => (
          <section key={issue.id} className="mb-3">
            <h2 className="font-semibold">Issue note {issue.number} · {formatDateTime(issue.issuedAt)} · {issue.issuedByName}{issue.collectedBy ? ` · collected by ${issue.collectedBy}` : ""}</h2>
            <ul>{issue.batches.map((b, i) => <li key={i}>{b.product}: {b.quantity} from batch {b.lotNumber}{b.expiryDate ? `, expires ${formatDate(b.expiryDate)}` : ""}</li>)}</ul>
          </section>
        ))}
        {r.closeReason && <p className="mb-3">Rest closed by {r.closedByName}: {r.closeReason}</p>}
        <footer className="mt-8 grid grid-cols-3 gap-6">
          <div className="border-t border-black pt-1">Requested by {r.requestedByName}<br />{r.submittedAt ? formatDate(r.submittedAt) : ""}</div>
          <div className="border-t border-black pt-1">Approved by {r.decidedByName ?? ""}<br />{r.decidedAt ? formatDate(r.decidedAt) : ""}</div>
          <div className="border-t border-black pt-1">Received by (ward)<br />Date:</div>
        </footer>
      </article>
    </PrintArea>
  );
}
