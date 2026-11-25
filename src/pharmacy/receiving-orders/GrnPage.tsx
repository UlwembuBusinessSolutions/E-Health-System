import { useState } from "react";
import { Link, useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { Info, Printer, Undo2 } from "lucide-react";
import { getOrganizationSelf } from "@/shared/api/organization";
import { getGrn, reverseGrn, type Grn } from "@/shared/api/pharmacyReceivingOrders";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { StatusPill } from "@/shared/components/StatusPill";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { Modal } from "@/pharmacy/components/Modal";
import { PrintArea } from "@/pharmacy/components/PrintArea";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { formatDate, formatDateTime } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { DELIVERY_LABEL, DELIVERY_TONE, ORDER_TYPE_LABEL, formatRands } from "@/pharmacy/purchase-orders/purchaseOrderLabels";
import { REJECT_LABEL } from "./receiveForm";

/** One GRN: what arrived against the order, batch by batch, what is still owed, and its paper copy. */
export function GrnPage() {
  const { receiptId } = useParams<{ receiptId: string }>();
  const grn = useQuery({ queryKey: pharmacyKeys.grns.detail(receiptId ?? ""), queryFn: () => getGrn(receiptId as string), enabled: !!receiptId });
  if (grn.isLoading) return <Card className="p-0"><SkeletonRows rows={6} /></Card>;
  if (grn.isError || !grn.data) return <ErrorState message={describeError(grn.error)} onRetry={() => void grn.refetch()} />;
  return <GrnView grn={grn.data} />;
}

function GrnView({ grn: g }: { grn: Grn }) {
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const [reversing, setReversing] = useState(false);
  const [reason, setReason] = useState("");
  const reverse = useMutation({
    mutationFn: () => reverseGrn(g.id, reason.trim()),
    onSuccess: (updated) => {
      queryClient.setQueryData(pharmacyKeys.grns.detail(updated.id), updated);
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.grns.all });
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.purchaseOrders.all });
      setReversing(false);
      showToast(`${updated.number} reversed. Its stock is off the shelf and owed on ${updated.orderNumber} again.`, "success");
    },
    onError: (error) => showToast(describeError(error), "error"),
  });
  const owedAfter = g.orderOwedPacks;

  return (
    <div>
      <p className="mb-1.5 text-[13px]">
        <Link to="/app/pharmacy/receive-orders?tab=grns" className="text-text-accent hover:underline">GRNs</Link>
        <span className="text-text-secondary"> / {g.number}</span>
      </p>
      <div className="mb-5 flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 className="text-[22px] font-semibold text-text-primary"><span className="font-mono text-[20px]">{g.number}</span> · {g.supplier}</h1>
            {g.reversed ? <StatusPill tone="danger">Reversed</StatusPill> : <StatusPill tone="success">Posted</StatusPill>}
          </div>
          <p className="mt-1 text-[14px] text-text-secondary">
            {g.clinic} · received by {g.receivedByName} on {formatDateTime(g.receivedAt)}{g.checkedByName ? ` · checked by ${g.checkedByName}` : ""}
          </p>
        </div>
        <div className="flex flex-wrap gap-2.5">
          <Button variant="secondary" icon={<Printer className="size-4" aria-hidden />} onClick={() => window.print()}>Print GRN</Button>
          {!g.reversed && g.canReverse && (
            <Button variant="secondary" icon={<Undo2 className="size-4" aria-hidden />} onClick={() => { setReason(""); setReversing(true); }}>Reverse GRN…</Button>
          )}
        </div>
      </div>

      {g.reversed && (
        <p role="note" className="mb-4 rounded-lg border border-danger-500/40 bg-critical-50 px-4 py-3 text-[13.5px] text-critical-600">
          Reversed by {g.reversedByName} on {formatDateTime(g.reversedAt!)}{g.reversalReason ? `: “${g.reversalReason}”` : "."} Its stock left the shelf and is owed on the order again.
        </p>
      )}
      {!g.reversed && !g.canReverse && g.reverseBlockedReason && (
        <div role="note" className="mb-4 flex gap-3 rounded-xl border border-border-subtle bg-surface-sunken px-4 py-3 text-[13px] text-text-secondary">
          <Info className="mt-0.5 size-4 shrink-0" aria-hidden /><p>{g.reverseBlockedReason}</p>
        </div>
      )}

      <Card className="mb-4 p-5">
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
          <Fact label="Purchase order" value={g.orderNumber} link={`/app/pharmacy/purchase-orders/${g.orderId}`}
            detail={g.voucherNumber ? `Voucher ${g.voucherNumber}` : undefined} />
          <Fact label="Invoice or delivery note" value={g.invoiceNumber ?? "—"} />
          <Fact label="Order type" value={g.orderType ? ORDER_TYPE_LABEL[g.orderType] : "—"} detail={g.expectedDelivery ? `Expected ${formatDate(g.expectedDelivery)}` : undefined} />
          <div className="rounded-xl bg-surface-sunken px-4 py-3">
            <p className="text-[12px] text-text-secondary">The order now</p>
            <p className="mt-0.5"><StatusPill tone={DELIVERY_TONE[g.orderDeliveryStatus]}>{DELIVERY_LABEL[g.orderDeliveryStatus]}</StatusPill></p>
            <p className="mt-1 text-[12.5px] text-text-secondary">{g.orderDeliveryStatus === "CLOSED_SHORT" ? "Closed short" : `${owedAfter} ${owedAfter === 1 ? "pack" : "packs"} still owed`}</p>
          </div>
        </div>
      </Card>

      <Card className="mb-4 p-0">
        <div className="relative overflow-x-auto">
          <table className="w-full min-w-[60rem] text-[13.5px]" aria-label="GRN lines">
            <thead>
              <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                <th scope="col" className="px-5 py-2.5">Product</th>
                <th scope="col" className="px-3 py-2.5">Batch · expiry</th>
                <th scope="col" className="px-3 py-2.5 text-right">Delivered</th>
                <th scope="col" className="px-3 py-2.5 text-right">Kept</th>
                <th scope="col" className="px-3 py-2.5 text-right">Rejected</th>
                <th scope="col" className="px-3 py-2.5 text-right">Approved · received to date</th>
                <th scope="col" className="px-3 py-2.5 text-right">Pack cost</th>
                <th scope="col" className="px-5 py-2.5 text-right">Value</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border-subtle">
              {g.lines.map((l) => l.batches.map((b, i) => (
                <tr key={`${l.orderLineId}-${i}`} className="align-top">
                  {i === 0 && (
                    <td className="px-5 py-2.5" rowSpan={l.batches.length}>
                      <span className="font-medium text-text-primary">{l.productName}</span>
                      <span className="block text-[12px] text-text-secondary"><span className="font-mono">{l.productCode}</span> · {l.unitsPerPack > 1 ? `${l.unitsPerPack} per pack` : "sold singly"}</span>
                    </td>
                  )}
                  <td className="px-3 py-2.5">
                    <span className="font-mono">{b.lotNumber}</span>
                    <span className="block text-[12px] text-text-secondary">{b.expiryDate ? `Expires ${formatDate(b.expiryDate)}` : "No expiry"}
                      {b.temperatureC !== null ? ` · ${b.temperatureC} °C${b.coldBoxIntact === false ? ", box damaged" : ""}` : ""}</span>
                    {b.flagReason && <span className="mt-0.5 block text-[12px] font-medium text-critical-600">{REJECT_LABEL[b.flagReason]}{b.flagNote ? `: ${b.flagNote}` : ""}</span>}
                    {b.invoicePackCost !== null && b.invoicePackCost !== l.packCost && (
                      <span className="mt-0.5 block text-[12px] font-medium text-warning-600">Invoiced at {formatRands(b.invoicePackCost)} a pack</span>
                    )}
                  </td>
                  <td className="px-3 py-2.5 text-right tabular-nums">{b.deliveredPacks}</td>
                  <td className="px-3 py-2.5 text-right font-semibold tabular-nums">{b.acceptedPacks}</td>
                  <td className={clsx("px-3 py-2.5 text-right tabular-nums", b.rejectedPacks > 0 && "font-semibold text-critical-600")}>{b.rejectedPacks}</td>
                  {i === 0 && (
                    <td className="px-3 py-2.5 text-right tabular-nums" rowSpan={l.batches.length}>
                      {l.approvedPacks} · {l.receivedPacksToDate}
                      <span className="block text-[12px] text-text-secondary">{l.owedPacksNow > 0 ? `${l.owedPacksNow} still owed` : "nothing owed"}</span>
                    </td>
                  )}
                  {i === 0 && <td className="px-3 py-2.5 text-right tabular-nums" rowSpan={l.batches.length}>{formatRands(l.packCost)}</td>}
                  {i === 0 && <td className="px-5 py-2.5 text-right font-medium tabular-nums" rowSpan={l.batches.length}>{formatRands(l.value)}</td>}
                </tr>
              )))}
            </tbody>
          </table>
        </div>
        <dl className="flex flex-wrap justify-end gap-x-8 gap-y-2 border-t border-border-subtle px-5 py-4">
          <div><dt className="text-[12px] text-text-secondary">Packs kept</dt><dd className="text-[16px] font-semibold tabular-nums">{g.acceptedPacks}</dd></div>
          <div><dt className="text-[12px] text-text-secondary">Rejected</dt><dd className="text-[16px] font-semibold tabular-nums">{g.rejectedPacks}</dd></div>
          <div><dt className="text-[12px] text-text-secondary">GRN value (order prices)</dt><dd className="text-[16px] font-semibold tabular-nums text-text-accent">{formatRands(g.value)}</dd></div>
        </dl>
      </Card>

      <GrnPrint grn={g} />

      <Modal
        open={reversing}
        title={`Reverse ${g.number}`}
        onClose={() => setReversing(false)}
        dismissible={!reverse.isPending}
        footer={
          <>
            <Button variant="secondary" onClick={() => setReversing(false)}>Back</Button>
            <Button variant="danger" disabled={!reason.trim()} loading={reverse.isPending} onClick={() => reverse.mutate()}>Reverse GRN</Button>
          </>
        }
      >
        <p className="mb-3 text-[14px] text-text-secondary">
          The {g.acceptedPacks} {g.acceptedPacks === 1 ? "pack" : "packs"} it put on the shelf come off again, and they are owed on {g.orderNumber} once more. A reversed GRN stays on record.
        </p>
        <Input label="Reason" required value={reason} maxLength={500} placeholder="For example: received against the wrong order" onChange={(e) => setReason(e.target.value)} autoFocus />
      </Modal>
    </div>
  );
}

function Fact({ label, value, detail, link }: { label: string; value: string; detail?: string; link?: string }) {
  return (
    <div className="rounded-xl bg-surface-sunken px-4 py-3">
      <p className="text-[12px] text-text-secondary">{label}</p>
      {link ? <Link to={link} className="font-mono text-[14px] font-semibold text-text-accent hover:underline">{value}</Link>
        : <p className="text-[14px] font-semibold text-text-primary">{value}</p>}
      {detail && <p className="mt-0.5 text-[12.5px] text-text-secondary">{detail}</p>}
    </div>
  );
}

/**
 * The paper GRN: what this delivery brought, batch by batch, and what the
 * order still owes after it. Unlike Tshwane's print it doesn't call a GRN
 * short just because it is one of several deliveries.
 */
function GrnPrint({ grn: g }: { grn: Grn }) {
  const organisation = useQuery({ queryKey: ["organization", "self"], queryFn: getOrganizationSelf, staleTime: 10 * 60_000 });
  return (
    <PrintArea>
      <article className="text-[12px] text-black">
        <header className="mb-4 flex items-start justify-between gap-4 border-b-2 border-black pb-3">
          <div className="flex items-center gap-3">
            {organisation.data?.logoUrl && <img src={organisation.data.logoUrl} alt="" className="h-14 w-auto object-contain" />}
            <div>
              <p className="text-[14px] font-bold">{organisation.data?.displayName}</p>
              <p>{g.clinic}</p>
            </div>
          </div>
          <div className="text-right">
            <h1 className="text-[18px] font-bold">Goods received note</h1>
            <p className="font-mono text-[14px] font-semibold">{g.number}</p>
            <p>{g.reversed ? "Reversed" : "Posted"} · {formatDateTime(g.receivedAt)}</p>
          </div>
        </header>
        <dl className="mb-4 grid grid-cols-4 gap-x-4 gap-y-2">
          <div><dt className="font-semibold">Supplier</dt><dd>{g.supplier}{g.supplierCode ? ` (${g.supplierCode})` : ""}</dd></div>
          <div><dt className="font-semibold">Purchase order</dt><dd>{g.orderNumber}</dd></div>
          <div><dt className="font-semibold">Voucher</dt><dd>{g.voucherNumber ?? "—"}</dd></div>
          <div><dt className="font-semibold">Invoice / delivery note</dt><dd>{g.invoiceNumber ?? "—"}</dd></div>
        </dl>
        <table className="w-full border-collapse">
          <thead>
            <tr className="border-b border-black text-left">
              <th className="py-1">Product</th><th className="py-1">Batch</th><th className="py-1">Expiry</th>
              <th className="py-1 text-right">Delivered</th><th className="py-1 text-right">Kept</th><th className="py-1 text-right">Rejected</th>
              <th className="py-1 text-right">Still owed</th><th className="py-1 text-right">Value</th>
            </tr>
          </thead>
          <tbody>
            {g.lines.map((l) => l.batches.map((b, i) => (
              <tr key={`${l.orderLineId}-${i}`} className="border-b border-gray-300 align-top">
                <td className="py-1">{i === 0 ? l.productName : ""}{b.flagReason ? <span className="block text-[10.5px]">{REJECT_LABEL[b.flagReason]}{b.flagNote ? `: ${b.flagNote}` : ""}</span> : null}</td>
                <td className="py-1 font-mono">{b.lotNumber}</td>
                <td className="py-1">{b.expiryDate ? formatDate(b.expiryDate) : "—"}</td>
                <td className="py-1 text-right">{b.deliveredPacks}</td>
                <td className="py-1 text-right">{b.acceptedPacks}</td>
                <td className="py-1 text-right">{b.rejectedPacks}</td>
                <td className="py-1 text-right">{i === 0 ? l.owedPacksNow : ""}</td>
                <td className="py-1 text-right">{i === 0 ? formatRands(l.value) : ""}</td>
              </tr>
            )))}
          </tbody>
          <tfoot>
            <tr><td colSpan={7} className="py-1 text-right font-semibold">GRN value (order prices)</td><td className="py-1 text-right font-bold">{formatRands(g.value)}</td></tr>
          </tfoot>
        </table>
        <p className="mt-2 text-[10.5px]">Kept packs are on the shelf; rejected packs were refused and stay owed by the supplier. Value = kept packs × the order&rsquo;s pack cost.</p>
        <div className="mt-10 grid grid-cols-3 gap-6">
          {[["Received by", g.receivedByName], ["Checked by", g.checkedByName ?? ""], ["Authorised by", ""]].map(([role, name]) => (
            <div key={role}><div className="h-8 border-b border-black" /><p className="mt-1 font-semibold">{role}</p><p>{name}</p></div>
          ))}
        </div>
      </article>
    </PrintArea>
  );
}
