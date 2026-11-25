import { useQuery } from "@tanstack/react-query";
import { getOrganizationSelf } from "@/shared/api/organization";
import type { PurchaseOrderDetail } from "@/shared/api/pharmacyPurchaseOrders";
import { PrintArea } from "@/pharmacy/components/PrintArea";
import { formatDate, formatDateTime } from "@/pharmacy/lib/format";
import { DELIVERY_LABEL, ORDER_TYPE_LABEL, STATUS_LABEL, formatRands } from "./purchaseOrderLabels";

/**
 * The paper copy for the supplier and the file: the organisation's letterhead,
 * the order, ordered and approved packs per line, and one total (lines plus
 * charges, the same figure as the screen). Tshwane's print says "Amount =
 * Request Qty x Per Pack Cost" while using the approved quantity; this says
 * what it uses.
 */
export function PurchaseOrderPrint({ order: o }: { order: PurchaseOrderDetail }) {
  const organisation = useQuery({ queryKey: ["organization", "self"], queryFn: getOrganizationSelf, staleTime: 10 * 60_000 });
  const decided = o.lines.some((l) => l.approvedPacks !== null);
  return (
    <PrintArea>
      <article className="text-[12px] text-black">
        <header className="mb-4 flex items-start justify-between gap-4 border-b-2 border-black pb-3">
          <div className="flex items-center gap-3">
            {organisation.data?.logoUrl && <img src={organisation.data.logoUrl} alt="" className="h-14 w-auto object-contain" />}
            <div>
              <p className="text-[14px] font-bold">{organisation.data?.displayName}</p>
              <p>{o.clinic}</p>
            </div>
          </div>
          <div className="text-right">
            <h1 className="text-[18px] font-bold">Purchase order</h1>
            <p className="font-mono text-[14px] font-semibold">{o.number}</p>
            <p>{STATUS_LABEL[o.status]}{o.deliveryStatus !== "NOT_DUE" ? ` · ${DELIVERY_LABEL[o.deliveryStatus]}` : ""}</p>
          </div>
        </header>

        <dl className="mb-4 grid grid-cols-4 gap-x-4 gap-y-2">
          <div><dt className="font-semibold">Supplier</dt><dd>{o.supplier.name}{o.supplier.code ? ` (${o.supplier.code})` : ""}</dd></div>
          <div><dt className="font-semibold">Voucher</dt><dd>{o.voucherNumber ?? "—"}</dd></div>
          <div><dt className="font-semibold">Order type</dt><dd>{o.orderType ? ORDER_TYPE_LABEL[o.orderType] : "—"}</dd></div>
          <div><dt className="font-semibold">Account</dt><dd>{o.account ? `${o.account.accountNumber} · ${o.account.name}` : "—"}</dd></div>
          <div><dt className="font-semibold">Ordered</dt><dd>{formatDateTime(o.createdAt)} by {o.createdByName}</dd></div>
          <div><dt className="font-semibold">Approved</dt><dd>{o.approvedAt ? `${formatDateTime(o.approvedAt)} by ${o.approvedByName}` : "—"}</dd></div>
          <div><dt className="font-semibold">Posted</dt><dd>{o.postedAt ? `${formatDateTime(o.postedAt)} by ${o.postedByName}` : "—"}</dd></div>
          <div><dt className="font-semibold">Expected delivery</dt><dd>{o.expectedDelivery ? formatDate(o.expectedDelivery) : "—"}</dd></div>
        </dl>

        <table className="mb-3 w-full border-collapse">
          <thead>
            <tr className="border-b border-black text-left">
              <th className="py-1">#</th>
              <th className="py-1">Product</th>
              <th className="py-1">Code</th>
              <th className="py-1 text-right">Packs ordered</th>
              {decided && <th className="py-1 text-right">Packs approved</th>}
              <th className="py-1 text-right">Units</th>
              <th className="py-1 text-right">Pack cost</th>
              <th className="py-1 text-right">Line total</th>
            </tr>
          </thead>
          <tbody>
            {o.lines.map((l) => (
              <tr key={l.id} className="border-b border-gray-300 align-top">
                <td className="py-1">{l.lineNo}</td>
                <td className="py-1">{l.productName}{l.aboveMaxReason ? <span className="block text-[10.5px]">Above maximum: {l.aboveMaxReason}</span> : null}</td>
                <td className="py-1 font-mono">{l.productCode}</td>
                <td className="py-1 text-right">{l.packs}</td>
                {decided && <td className="py-1 text-right">{l.approvedPacks ?? "—"}</td>}
                <td className="py-1 text-right">{l.units.toLocaleString("en-US")}</td>
                <td className="py-1 text-right">{formatRands(l.packCost)}</td>
                <td className="py-1 text-right">{formatRands(l.value)}</td>
              </tr>
            ))}
          </tbody>
          <tfoot>
            <tr><td colSpan={decided ? 7 : 6} className="pt-2 text-right font-semibold">Products</td><td className="pt-2 text-right">{formatRands(o.linesValue)}</td></tr>
            <tr><td colSpan={decided ? 7 : 6} className="text-right font-semibold">Delivery and other charges</td><td className="text-right">{formatRands(o.charges)}</td></tr>
            <tr><td colSpan={decided ? 7 : 6} className="text-right text-[13px] font-bold">Order total</td><td className="text-right text-[13px] font-bold">{formatRands(o.total)}</td></tr>
          </tfoot>
        </table>
        <p className="mb-4 text-[10.5px]">
          Line total = {decided ? "packs approved" : "packs ordered"} × pack cost. Please quote {o.number}{o.voucherNumber ? ` and voucher ${o.voucherNumber}` : ""} on your invoice and delivery note.
        </p>
        {o.notes && <p className="mb-4"><span className="font-semibold">Notes: </span>{o.notes}</p>}

        <footer className="mt-10 grid grid-cols-3 gap-8">
          {[["Approved by", o.approvedByName], ["Posted by", o.postedByName], ["Received by", null]].map(([label, name]) => (
            <div key={label}>
              <div className="mb-1 h-8 border-b border-black" />
              <p className="font-semibold">{label}</p>
              <p>{name ?? "Name and date"}</p>
            </div>
          ))}
        </footer>
      </article>
    </PrintArea>
  );
}
