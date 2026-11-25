import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { Info, PackageCheck, Pencil, Printer, Send } from "lucide-react";
import { ApiError } from "@/shared/api/client";
import {
  approvePurchaseOrder,
  cancelPurchaseOrder,
  declinePurchaseOrder,
  getPurchaseOrder,
  postPurchaseOrder,
  submitPurchaseOrder,
  type PurchaseOrderDetail,
} from "@/shared/api/pharmacyPurchaseOrders";
import { closeOrderShort } from "@/shared/api/pharmacyReceivingOrders";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { StatusPill } from "@/shared/components/StatusPill";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ConfirmDialog } from "@/pharmacy/components/ConfirmDialog";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { CheckField } from "@/pharmacy/components/formFields";
import { Modal } from "@/pharmacy/components/Modal";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { StaleNotice } from "@/pharmacy/components/StaleNotice";
import { formatDate, formatDateTime } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { PurchaseOrderPrint } from "./PurchaseOrderPrint";
import { DELIVERY_LABEL, DELIVERY_TONE, EVENT_LABEL, ORDER_TYPE_LABEL, STATUS_LABEL, STATUS_TONE, formatRands } from "./purchaseOrderLabels";

type Dialog = "decline" | "cancel" | "closeShort" | null;

/** One purchase order: what it is, where it has got to, and the next step for the person looking at it. */
export function PurchaseOrderDetailPage() {
  const { orderId } = useParams<{ orderId: string }>();
  const order = useQuery({
    queryKey: pharmacyKeys.purchaseOrders.detail(orderId ?? ""),
    queryFn: () => getPurchaseOrder(orderId as string),
    enabled: !!orderId,
  });
  if (order.isLoading) return <Card className="p-0"><SkeletonRows rows={8} /></Card>;
  if (order.isError || !order.data) return <ErrorState message={describeError(order.error)} onRetry={() => void order.refetch()} />;
  return <OrderView key={order.data.version} order={order.data} />;
}

function OrderView({ order: o }: { order: PurchaseOrderDetail }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const [dialog, setDialog] = useState<Dialog>(null);
  const [reason, setReason] = useState("");
  const [stale, setStale] = useState<string | null>(null);
  const [voucher, setVoucher] = useState(o.voucherNumber ?? "");
  const [approved, setApproved] = useState<Record<string, string>>(() => Object.fromEntries(o.lines.map((l) => [l.id, String(l.packs)])));
  const [emailSupplier, setEmailSupplier] = useState(false);

  function refreshed(detail: PurchaseOrderDetail, message: string) {
    queryClient.setQueryData(pharmacyKeys.purchaseOrders.detail(detail.id), detail);
    void queryClient.invalidateQueries({ queryKey: pharmacyKeys.purchaseOrders.all });
    setDialog(null);
    showToast(message, "success");
  }

  function failed(error: unknown) {
    if (error instanceof ApiError && error.fieldErrors?.conflict === "stale") {
      setDialog(null);
      return setStale(error.message);
    }
    showToast(describeError(error), "error");
  }

  const submit = useMutation({ mutationFn: () => submitPurchaseOrder(o.id, o.version), onSuccess: (d) => refreshed(d, `${d.number} sent for approval.`), onError: failed });
  const cancel = useMutation({ mutationFn: () => cancelPurchaseOrder(o.id, o.version, reason.trim() || null), onSuccess: (d) => refreshed(d, `${d.number} cancelled.`), onError: failed });
  const decline = useMutation({ mutationFn: () => declinePurchaseOrder(o.id, o.version, reason.trim()), onSuccess: (d) => refreshed(d, `${d.number} declined. ${o.createdByName} is emailed the reason.`), onError: failed });
  const approve = useMutation({
    mutationFn: () => approvePurchaseOrder(o.id, o.version, voucher.trim(), o.lines.map((l) => ({ lineId: l.id, approvedPacks: Number(approved[l.id]) }))),
    onSuccess: (d) => refreshed(d, `${d.number} approved. Post it to the supplier when you're ready.`),
    onError: failed,
  });
  const post = useMutation({
    mutationFn: () => postPurchaseOrder(o.id, o.version, emailSupplier),
    onSuccess: (d) => refreshed(d, d.supplierEmailedTo ? `${d.number} posted and emailed to ${d.supplierEmailedTo}.` : `${d.number} posted.`),
    onError: failed,
  });
  const closeShort = useMutation({
    mutationFn: () => closeOrderShort(o.id, o.version, reason.trim()),
    onSuccess: (d) => refreshed(d, `${d.number} closed short. What wasn't delivered is no longer on order.`),
    onError: failed,
  });
  const owedPacks = o.lines.reduce((sum, l) => sum + l.owedPacks, 0);

  const pending = o.status === "PENDING_APPROVAL";
  const approvalErrors = o.lines.filter((l) => {
    const value = approved[l.id];
    return !/^\d+$/.test(value ?? "") || Number(value) > l.packs;
  });
  const approvedValue = o.lines.reduce((sum, l) => sum + (/^\d+$/.test(approved[l.id] ?? "") ? Number(approved[l.id]) * l.packCost : 0), 0);
  const nothingApproved = o.lines.every((l) => Number(approved[l.id] || 0) === 0);
  const voucherProblem = !voucher.trim() ? "Needed to approve." : !/^[A-Za-z0-9][A-Za-z0-9 /._-]{0,39}$/.test(voucher.trim()) ? "Up to 40 letters, digits, spaces and / . _ -." : null;

  return (
    <div>
      <p className="mb-1.5 text-[13px]"><Link to="/app/pharmacy/purchase-orders" className="text-text-accent hover:underline">Purchase orders</Link><span className="text-text-secondary"> / {o.number}</span></p>
      <div className="mb-5 flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 className="text-[22px] font-semibold text-text-primary"><span className="font-mono text-[20px]">{o.number}</span> · {o.supplier.name}</h1>
            <StatusPill tone={STATUS_TONE[o.status]}>{STATUS_LABEL[o.status]}</StatusPill>
            {o.deliveryStatus !== "NOT_DUE" && <StatusPill tone={DELIVERY_TONE[o.deliveryStatus]}>{DELIVERY_LABEL[o.deliveryStatus]}</StatusPill>}
          </div>
          <p className="mt-1 text-[14px] text-text-secondary">{o.clinic} · ordered by {o.createdByName} on {formatDateTime(o.createdAt)}</p>
        </div>
        <div className="flex flex-wrap gap-2.5">
          <Button variant="secondary" icon={<Printer className="size-4" aria-hidden />} onClick={() => window.print()}>Print</Button>
          {o.actions.canEdit && <Button variant="secondary" icon={<Pencil className="size-4" aria-hidden />} onClick={() => navigate(`/app/pharmacy/purchase-orders/${o.id}/edit`)}>Edit draft</Button>}
          {o.actions.canCancel && <Button variant="secondary" onClick={() => { setReason(""); setDialog("cancel"); }}>Cancel order</Button>}
          {o.actions.canSubmit && <Button icon={<Send className="size-4" aria-hidden />} loading={submit.isPending} onClick={() => submit.mutate()}>Send for approval</Button>}
          {o.actions.canCloseShort && <Button variant="secondary" onClick={() => { setReason(""); setDialog("closeShort"); }}>Close short…</Button>}
          {o.actions.canReceive && <Button icon={<PackageCheck className="size-4" aria-hidden />} onClick={() => navigate(`/app/pharmacy/purchase-orders/${o.id}/receive`)}>Receive delivery</Button>}
        </div>
      </div>

      {stale && <StaleNotice message={stale} onReload={() => { setStale(null); void queryClient.invalidateQueries({ queryKey: pharmacyKeys.purchaseOrders.detail(o.id) }); }} />}
      {o.status === "DECLINED" && (
        <p role="note" className="mb-4 rounded-lg border border-danger-500/40 bg-critical-50 px-4 py-3 text-[13.5px] text-critical-600">
          Declined by {o.declinedByName} on {formatDateTime(o.declinedAt!)}: &ldquo;{o.declineReason}&rdquo;
        </p>
      )}
      {o.deliveryStatus === "CLOSED_SHORT" && o.closedShortAt && (
        <p role="note" className="mb-4 rounded-lg border border-danger-500/40 bg-critical-50 px-4 py-3 text-[13.5px] text-critical-600">
          Closed short by {o.closedShortByName} on {formatDateTime(o.closedShortAt)}: &ldquo;{o.closeShortReason}&rdquo;. What wasn&rsquo;t delivered is no longer on order.
        </p>
      )}
      {o.status === "CANCELLED" && (
        <p role="note" className="mb-4 rounded-lg border border-border-strong bg-surface-sunken px-4 py-3 text-[13.5px] text-text-primary">
          Cancelled by {o.cancelledByName} on {formatDateTime(o.cancelledAt!)}{o.cancelReason ? `: “${o.cancelReason}”` : "."}
        </p>
      )}

      <Card className="mb-4 p-5">
        <Progress order={o} />
        <div className="mt-5 grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
          <Fact label="Supplier" value={`${o.supplier.name}${o.supplier.code ? ` · ${o.supplier.code}` : ""}`}
            detail={o.supplierEmailedTo ? `Order emailed to ${o.supplierEmailedTo}` : o.supplier.email ?? "No email on file"} />
          <Fact label="Order type · voucher" value={o.orderType ? ORDER_TYPE_LABEL[o.orderType] : "Not chosen yet"} detail={o.voucherNumber ? `Voucher ${o.voucherNumber}` : "No voucher yet"} />
          <Fact label="Account" value={o.account ? `${o.account.accountNumber} · ${o.account.name}` : o.accountRequired ? "Not chosen yet" : "Not used by this clinic"} />
          <Fact label="Expected delivery" value={o.expectedDelivery ? formatDate(o.expectedDelivery) : "Not set"} />
        </div>
        {o.notes && <p className="mt-4 rounded-xl bg-surface-sunken px-4 py-3 text-[13.5px]"><span className="font-semibold">Notes for the supplier: </span>{o.notes}</p>}
      </Card>

      {pending && !o.actions.canDecide && (
        <div role="note" className="mb-4 flex gap-3 rounded-xl border border-warning-500/30 bg-warning-50 px-4 py-3.5 text-[13.5px] text-warning-600">
          <Info className="mt-0.5 size-4 shrink-0" aria-hidden />
          <div>
            <p className="font-semibold">Waiting for approval{o.approvers.length > 0 ? ` by ${o.approvers.join(", ")}` : ""}.</p>
            {o.approvers.length === 0 && <p>No other pharmacist with a current SAPC registration works at {o.clinic}. Ask an administrator to assign one.</p>}
            {o.actions.decisionBlockedReason && <p>{o.actions.decisionBlockedReason}</p>}
          </div>
        </div>
      )}

      {pending && o.actions.canDecide ? (
        <Card className="mb-4 p-0">
          <div className="flex flex-wrap items-end justify-between gap-4 border-b border-border-subtle px-5 py-4">
            <div>
              <h2 className="text-[15px] font-semibold text-text-primary">Approve this order</h2>
              <p className="text-[13px] text-text-secondary">Approve each line in full, fewer packs, or 0 to leave it off. The voucher is required.</p>
            </div>
            <div className="w-full sm:w-72">
              <Input label="Voucher number" required value={voucher} maxLength={40} error={voucher && voucherProblem ? voucherProblem : undefined}
                hint={!voucher ? "Needed to approve." : undefined} onChange={(e) => setVoucher(e.target.value)} />
            </div>
          </div>
          <div className="relative overflow-x-auto">
            <LinesTable order={o} approved={approved} onApprovedChange={(id, value) => setApproved((current) => ({ ...current, [id]: value }))} />
          </div>
          <div className="flex flex-wrap items-center justify-between gap-4 border-t border-border-subtle px-5 py-4">
            <dl className="flex flex-wrap gap-x-8 gap-y-2">
              <div><dt className="text-[12px] text-text-secondary">Products approved</dt><dd className="text-[18px] font-semibold tabular-nums">{formatRands(approvedValue)}</dd></div>
              <div><dt className="text-[12px] text-text-secondary">Charges</dt><dd className="text-[18px] font-semibold tabular-nums">{formatRands(o.charges)}</dd></div>
              <div><dt className="text-[12px] text-text-secondary">Order total</dt><dd className="text-[18px] font-semibold tabular-nums text-text-accent">{formatRands(approvedValue + o.charges)}</dd></div>
            </dl>
            <div className="flex flex-wrap gap-3">
              <Button variant="secondary" onClick={() => { setReason(""); setDialog("decline"); }}>Decline…</Button>
              <Button
                loading={approve.isPending}
                disabled={approvalErrors.length > 0 || nothingApproved || !!voucherProblem}
                onClick={() => approve.mutate()}
              >
                Approve order
              </Button>
            </div>
          </div>
          {(approvalErrors.length > 0 || nothingApproved) && (
            <p className="px-5 pb-4 text-[12.5px] font-medium text-critical-600">
              {nothingApproved ? "Approve at least one line, or decline the order." : "Approved packs are whole numbers from 0 up to what was ordered."}
            </p>
          )}
        </Card>
      ) : (
        <Card className="mb-4 p-0">
          <div className="relative overflow-x-auto"><LinesTable order={o} /></div>
          <dl className="flex flex-wrap justify-end gap-x-8 gap-y-2 border-t border-border-subtle px-5 py-4">
            <div><dt className="text-[12px] text-text-secondary">Products</dt><dd className="text-[16px] font-semibold tabular-nums">{formatRands(o.linesValue)}</dd></div>
            <div><dt className="text-[12px] text-text-secondary">Charges</dt><dd className="text-[16px] font-semibold tabular-nums">{formatRands(o.charges)}</dd></div>
            <div><dt className="text-[12px] text-text-secondary">Order total</dt><dd className="text-[16px] font-semibold tabular-nums text-text-accent">{formatRands(o.total)}</dd></div>
          </dl>
        </Card>
      )}

      {o.actions.canPost && (
        <Card className="mb-4 flex flex-col gap-4 p-5 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <h2 className="text-[15px] font-semibold text-text-primary">Post to the supplier</h2>
            <p className="text-[13px] text-text-secondary">Approved by {o.approvedByName} on {formatDateTime(o.approvedAt!)}. Posting sends it out; deliveries are then received against it.</p>
            <div className="mt-3 max-w-md">
              {o.supplier.email ? (
                <CheckField label={`Email the order to ${o.supplier.email}`} hint="The supplier gets the full order: lines, voucher and expected delivery." checked={emailSupplier} onChange={setEmailSupplier} />
              ) : (
                <p className="text-[12.5px] text-text-secondary">{o.supplier.name} has no email address, so print the order and send it.</p>
              )}
            </div>
          </div>
          <Button icon={<Send className="size-4" aria-hidden />} loading={post.isPending} onClick={() => post.mutate()}>Post order</Button>
        </Card>
      )}

      {(o.deliveries.length > 0 || o.actions.canReceive) && (
        <Card className="mb-4 p-0">
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border-subtle px-5 py-4">
            <div>
              <h2 className="text-[15px] font-semibold text-text-primary">Deliveries · {o.deliveries.length}</h2>
              <p className="text-[13px] text-text-secondary">
                {o.deliveryStatus === "RECEIVED" ? "Everything approved has arrived."
                  : o.deliveryStatus === "CLOSED_SHORT" ? "Closed short: nothing more is expected."
                  : `${owedPacks} ${owedPacks === 1 ? "pack" : "packs"} still owed by the supplier.`}
              </p>
            </div>
            {o.actions.canReceive && <Button size="md" variant="secondary" icon={<PackageCheck className="size-4" aria-hidden />} onClick={() => navigate(`/app/pharmacy/purchase-orders/${o.id}/receive`)}>Receive delivery</Button>}
          </div>
          {o.deliveries.length === 0 ? (
            <p className="px-5 py-4 text-[13.5px] text-text-secondary">Nothing received yet. Receive the delivery when it arrives; the stock goes on the shelf as you do.</p>
          ) : (
            <ul className="divide-y divide-border-subtle">
              {o.deliveries.map((d) => (
                <li key={d.id} className="flex flex-wrap items-center justify-between gap-3 px-5 py-3 text-[13.5px]">
                  <span>
                    <Link to={`/app/pharmacy/grns/${d.id}`} className="font-mono font-semibold text-text-accent hover:underline">{d.number}</Link>
                    {d.reversed && <span className="ml-2"><StatusPill tone="danger">Reversed</StatusPill></span>}
                    <span className="block text-[12.5px] text-text-secondary">{formatDateTime(d.receivedAt)} · {d.receivedByName}{d.invoiceNumber ? ` · invoice ${d.invoiceNumber}` : ""}</span>
                  </span>
                  <span className={clsx("text-right tabular-nums", d.reversed && "text-text-secondary line-through")}>
                    {d.packs} {d.packs === 1 ? "pack" : "packs"} · {formatRands(d.value)}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </Card>
      )}

      <Card className="mb-4 p-5">
        <h2 className="mb-3 text-[15px] font-semibold text-text-primary">History</h2>
        <ol className="flex flex-col gap-3">
          {[...o.history].reverse().map((event, i) => (
            <li key={`${event.occurredAt}-${i}`} className="flex gap-2.5 text-[13px]">
              <span className={clsx("mt-1.5 size-2 shrink-0 rounded-full", event.kind === "EMAILED" ? "bg-brand-300" : event.kind === "DECLINED" || event.kind === "CANCELLED" || event.kind === "RECEIPT_REVERSED" || event.kind === "CLOSED_SHORT" ? "bg-critical-500" : "bg-brand-500")} aria-hidden />
              <span>
                <span className="block font-semibold text-text-primary">{EVENT_LABEL[event.kind]}{event.actorName ? ` · ${event.actorName}` : ""}</span>
                {event.detail && <span className="block text-text-primary">{event.detail}</span>}
                <span className="text-text-secondary">{formatDateTime(event.occurredAt)}</span>
              </span>
            </li>
          ))}
        </ol>
      </Card>

      <PurchaseOrderPrint order={o} />

      <Modal
        open={dialog === "decline"}
        title={`Decline ${o.number}`}
        onClose={() => setDialog(null)}
        dismissible={!decline.isPending}
        footer={
          <>
            <Button variant="secondary" onClick={() => setDialog(null)}>Back</Button>
            <Button variant="danger" disabled={!reason.trim()} loading={decline.isPending} onClick={() => decline.mutate()}>Decline order</Button>
          </>
        }
      >
        <p className="mb-3 text-[14px] text-text-secondary">{o.createdByName} is emailed this reason. A declined order can't be reopened; they can raise a new one.</p>
        <Input label="Reason" required value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} autoFocus />
      </Modal>
      <Modal
        open={dialog === "closeShort"}
        title={`Close ${o.number} short`}
        onClose={() => setDialog(null)}
        dismissible={!closeShort.isPending}
        footer={
          <>
            <Button variant="secondary" onClick={() => setDialog(null)}>Back</Button>
            <Button variant="danger" disabled={!reason.trim()} loading={closeShort.isPending} onClick={() => closeShort.mutate()}>Close short</Button>
          </>
        }
      >
        <p className="mb-3 text-[14px] text-text-secondary">
          The supplier won&rsquo;t deliver the {owedPacks} {owedPacks === 1 ? "pack" : "packs"} still owed. They stop counting as on order, so the Reorder sheet suggests them again. Nothing more can be received against this order.
        </p>
        <Input label="Reason" required value={reason} maxLength={500} placeholder="For example: supplier out of stock until March" onChange={(e) => setReason(e.target.value)} autoFocus />
      </Modal>
      <ConfirmDialog
        open={dialog === "cancel"}
        title={`Cancel ${o.number}?`}
        body={
          <div className="flex flex-col gap-3">
            <p>It won't be approved or sent. Its voucher number becomes free to use again.</p>
            <Input label="Reason (optional)" value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} />
          </div>
        }
        confirmLabel="Cancel order"
        cancelLabel="Keep it"
        tone="danger"
        loading={cancel.isPending}
        onConfirm={() => cancel.mutate()}
        onCancel={() => setDialog(null)}
      />
    </div>
  );
}

function Fact({ label, value, detail }: { label: string; value: string; detail?: string }) {
  return (
    <div className="rounded-xl bg-surface-sunken px-4 py-3">
      <p className="text-[12px] text-text-secondary">{label}</p>
      <p className="text-[14px] font-semibold text-text-primary">{value}</p>
      {detail && <p className="mt-0.5 text-[12.5px] text-text-secondary">{detail}</p>}
    </div>
  );
}

function Progress({ order: o }: { order: PurchaseOrderDetail }) {
  const stopped = o.status === "DECLINED" || o.status === "CANCELLED";
  const steps = [
    { label: "Sent for approval", done: !!o.submittedAt },
    { label: o.status === "DECLINED" ? "Declined" : o.status === "CANCELLED" ? "Cancelled" : "Approved", done: !!o.approvedAt || stopped },
    { label: "Posted", done: !!o.postedAt },
    { label: o.deliveryStatus === "PART_RECEIVED" ? "Part received" : o.deliveryStatus === "CLOSED_SHORT" ? "Closed short" : "Delivered", done: o.deliveryStatus === "RECEIVED" || o.deliveryStatus === "CLOSED_SHORT" },
  ];
  return (
    <ol aria-label="Progress" className="flex flex-wrap items-center gap-2.5">
      {steps.map((step, i) => {
        const failed = stopped && i === 1;
        return (
          <li key={step.label} className="flex items-center gap-2.5">
            {i > 0 && <span className={clsx("h-0.5 w-8 sm:w-14", step.done ? "bg-brand-500" : "bg-border-subtle")} aria-hidden />}
            <span className={clsx(
              "grid size-6 place-items-center rounded-full border-2 text-[11px] font-bold",
              step.done ? (failed ? "border-danger-500 bg-critical-500 text-white" : "border-brand-500 bg-brand-500 text-white") : "border-border-strong text-text-secondary",
            )} aria-hidden>{step.done ? (failed ? "✕" : "✓") : i + 1}</span>
            <span className={clsx("text-[13px] font-medium", step.done ? "text-text-primary" : "text-text-secondary")}>{step.label}</span>
          </li>
        );
      })}
    </ol>
  );
}

interface LinesTableProps {
  order: PurchaseOrderDetail;
  /** When given, the approved packs are inputs (the approval panel). */
  approved?: Record<string, string>;
  onApprovedChange?: (lineId: string, value: string) => void;
}

function LinesTable({ order: o, approved, onApprovedChange }: LinesTableProps) {
  const editing = !!approved && !!onApprovedChange;
  const showStock = o.status === "DRAFT" || o.status === "PENDING_APPROVAL";
  const decided = o.lines.some((l) => l.approvedPacks !== null);
  const receiving = o.status === "POSTED";
  return (
    <table className="w-full min-w-[62rem] text-[13.5px]" aria-label="Order lines">
      <thead>
        <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
          <th scope="col" className="px-5 py-2.5">Product</th>
          {showStock && <th scope="col" className="px-3 py-2.5 text-right">On hand</th>}
          {showStock && <th scope="col" className="px-3 py-2.5 text-right">Min / max</th>}
          <th scope="col" className="px-3 py-2.5 text-right">Packs ordered</th>
          {(editing || decided) && <th scope="col" className="px-3 py-2.5 text-right">Packs approved</th>}
          {receiving && <th scope="col" className="px-3 py-2.5 text-right">Received</th>}
          {receiving && <th scope="col" className="px-3 py-2.5 text-right">Still owed</th>}
          <th scope="col" className="px-3 py-2.5 text-right">Units</th>
          <th scope="col" className="px-3 py-2.5 text-right">Pack cost</th>
          <th scope="col" className="px-5 py-2.5 text-right">Line total</th>
        </tr>
      </thead>
      <tbody className="divide-y divide-border-subtle">
        {o.lines.map((l) => {
          const typed = approved?.[l.id] ?? "";
          const packs = editing ? (/^\d+$/.test(typed) ? Number(typed) : 0) : l.approvedPacks ?? l.packs;
          const invalid = editing && (!/^\d+$/.test(typed) || Number(typed) > l.packs);
          return (
            <tr key={l.id} className="align-top">
              <td className="px-5 py-2.5">
                <span className="font-medium text-text-primary">{l.productName}</span>
                <span className="block text-[12px] text-text-secondary"><span className="font-mono">{l.productCode}</span> · {l.unitsPerPack > 1 ? `${l.unitsPerPack} per pack` : "sold singly"}</span>
                {l.aboveMaxReason && <span className="mt-1 block text-[12px] text-warning-600">Above the maximum: {l.aboveMaxReason}</span>}
              </td>
              {showStock && <td className="px-3 py-2.5 text-right tabular-nums">{l.stock ? `${l.stock.onHand.toLocaleString("en-US")}${l.stock.onOrder ? ` (+${l.stock.onOrder.toLocaleString("en-US")} on order)` : ""}` : "—"}</td>}
              {showStock && <td className="px-3 py-2.5 text-right tabular-nums">{l.stock?.minimum ?? "—"} / {l.stock?.maximum ?? "—"}</td>}
              <td className="px-3 py-2.5 text-right tabular-nums">{l.packs}</td>
              {editing ? (
                <td className="px-3 py-2 text-right">
                  <input
                    inputMode="numeric"
                    value={typed}
                    onChange={(e) => onApprovedChange(l.id, e.target.value.replace(/[^\d]/g, "").slice(0, 5))}
                    aria-label={`Packs approved: ${l.productName}`}
                    aria-invalid={invalid}
                    className={clsx(
                      "h-10 w-20 rounded-lg border bg-surface-raised px-3 text-right text-[14px] tabular-nums text-text-primary focus:outline-none focus:ring-2 focus:ring-brand-400/40",
                      invalid ? "border-danger-500" : "border-border-strong focus:border-brand-500",
                    )}
                  />
                </td>
              ) : decided ? (
                <td className="px-3 py-2.5 text-right tabular-nums">{l.approvedPacks ?? "—"}</td>
              ) : null}
              {receiving && <td className="px-3 py-2.5 text-right tabular-nums">{l.receivedPacks}</td>}
              {receiving && (
                <td className={clsx("px-3 py-2.5 text-right tabular-nums", l.owedPacks > 0 && o.deliveryStatus !== "CLOSED_SHORT" ? "font-semibold text-warning-600" : "text-text-secondary")}>
                  {o.deliveryStatus === "CLOSED_SHORT" ? "—" : l.owedPacks}
                </td>
              )}
              <td className="px-3 py-2.5 text-right tabular-nums">{(packs * l.unitsPerPack).toLocaleString("en-US")}</td>
              <td className="px-3 py-2.5 text-right tabular-nums">{formatRands(l.packCost)}</td>
              <td className="px-5 py-2.5 text-right font-medium tabular-nums">{formatRands(packs * l.packCost)}</td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}
