import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { ClipboardCheck, PackageCheck, Plus, Thermometer, Trash2 } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { ApiError } from "@/shared/api/client";
import { getReceiveForm, receiveOrder, type ReceiveForm, type ReceiveFormLine, type RejectReason } from "@/shared/api/pharmacyReceivingOrders";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { StatusPill } from "@/shared/components/StatusPill";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { CheckField } from "@/pharmacy/components/formFields";
import { Modal } from "@/pharmacy/components/Modal";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { StaleNotice } from "@/pharmacy/components/StaleNotice";
import { formatDate } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { useAttemptKey } from "@/pharmacy/lib/useAttemptKey";
import { useUnsavedChangesGuard } from "@/pharmacy/lib/useUnsavedChangesGuard";
import { isoToday } from "@/pharmacy/purchase-orders/purchaseOrderForm";
import { DELIVERY_LABEL, DELIVERY_TONE, ORDER_TYPE_LABEL, formatRands } from "@/pharmacy/purchase-orders/purchaseOrderLabels";
import {
  NO_PROBLEMS,
  REJECT_LABEL,
  REJECT_REASONS,
  blankBatch,
  enteredAnything,
  fillOwed,
  tally,
  toPayload,
  totals,
  validate,
  type BatchDraft,
  type Drafts,
  type Problems,
} from "./receiveForm";

/** Pharmacy > Receive orders > a posted purchase order: issue a GRN for what arrived. */
export function ReceiveDeliveryPage() {
  const { orderId } = useParams<{ orderId: string }>();
  const form = useQuery({
    queryKey: pharmacyKeys.purchaseOrders.receiveForm(orderId ?? ""),
    queryFn: () => getReceiveForm(orderId as string),
    enabled: !!orderId,
  });
  if (form.isLoading) return <Card className="p-0"><SkeletonRows rows={6} /></Card>;
  if (form.isError || !form.data) return <ErrorState message={describeError(form.error)} onRetry={() => void form.refetch()} />;
  if (!form.data.canReceive) {
    return (
      <Card className="p-6 text-[14px]">
        <p className="mb-2 font-semibold text-text-primary">{form.data.number} can&rsquo;t be received</p>
        <p className="mb-3 text-text-secondary">{form.data.blockedReason}</p>
        <Link className="font-semibold text-text-accent hover:underline" to={`/app/pharmacy/purchase-orders/${form.data.orderId}`}>Open the order</Link>
      </Card>
    );
  }
  return <Receiver key={form.data.version} form={form.data} />;
}

function Receiver({ form }: { form: ReceiveForm }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const { user } = useAuth();
  const attempt = useAttemptKey();
  const today = isoToday();
  const [invoiceNumber, setInvoiceNumber] = useState("");
  const [checkedBy, setCheckedBy] = useState("");
  const [drafts, setDrafts] = useState<Drafts>({});
  const [problems, setProblems] = useState<Problems>(NO_PROBLEMS);
  const [reviewing, setReviewing] = useState(false);
  const [stale, setStale] = useState<string | null>(null);
  const changed = enteredAnything(drafts, invoiceNumber, checkedBy);
  useUnsavedChangesGuard(changed, "You haven't posted this GRN. Leave without receiving the delivery?");

  const sums = totals(form, drafts);
  const owedLines = form.lines.filter((l) => l.owedPacks > 0);

  const post = useMutation({
    mutationFn: () => {
      const payload = toPayload(form, invoiceNumber, checkedBy, drafts);
      return receiveOrder(form.orderId, payload, attempt.keyFor(payload));
    },
    onSuccess: (grn) => {
      attempt.settle();
      setDrafts({});
      setInvoiceNumber("");
      setCheckedBy("");
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.purchaseOrders.all });
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.grns.all });
      queryClient.setQueryData(pharmacyKeys.grns.detail(grn.id), grn);
      showToast(`${grn.number} posted. ${grn.acceptedPacks} ${grn.acceptedPacks === 1 ? "pack is" : "packs are"} on the shelf.`, "success");
      navigate(`/app/pharmacy/grns/${grn.id}`, { replace: true });
    },
    onError: (error) => {
      attempt.settle(error);
      setReviewing(false);
      if (error instanceof ApiError && error.fieldErrors?.conflict === "stale") return setStale(error.message);
      setProblems({ messages: [describeError(error, "The GRN couldn't be posted.")], batches: {}, lines: {} });
    },
  });

  function review() {
    const found = validate(form, invoiceNumber, checkedBy, drafts, today);
    setProblems(found);
    if (found.messages.length === 0) setReviewing(true);
  }

  function setLine(lineId: string, update: (batches: BatchDraft[]) => BatchDraft[]) {
    setDrafts((current) => ({ ...current, [lineId]: update(current[lineId] ?? []) }));
  }

  return (
    <div className="pb-4">
      <p className="mb-1.5 text-[13px]">
        <Link to="/app/pharmacy/receive-orders" className="text-text-accent hover:underline">Receive orders</Link>
        <span className="text-text-secondary"> / </span>
        <Link to={`/app/pharmacy/purchase-orders/${form.orderId}`} className="font-mono text-text-accent hover:underline">{form.number}</Link>
        <span className="text-text-secondary"> / Receive delivery</span>
      </p>
      <PageHeader
        title={`Receive ${form.number}`}
        description="Check the delivery against the order, batch by batch. The stock goes on the shelf when you post the GRN."
        action={<StatusPill tone={DELIVERY_TONE[form.deliveryStatus]}>{DELIVERY_LABEL[form.deliveryStatus]}</StatusPill>}
      />
      {stale && <StaleNotice message={stale} onReload={() => { setStale(null); void queryClient.invalidateQueries({ queryKey: pharmacyKeys.purchaseOrders.receiveForm(form.orderId) }); }} />}
      {problems.messages.length > 0 && (
        <div role="alert" className="mb-4 rounded-lg border border-danger-500/40 bg-critical-50 px-4 py-3 text-[13.5px] text-critical-600">
          <ul className="list-disc pl-5">{problems.messages.map((p) => <li key={p}>{p}</li>)}</ul>
        </div>
      )}

      <Card className="mb-4 p-5 sm:p-6">
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
          <Fact label="Supplier" value={form.supplier} detail={form.supplierCode ?? undefined} />
          <Fact label="Clinic" value={form.clinic} />
          <Fact label="Order type · voucher" value={form.orderType ? ORDER_TYPE_LABEL[form.orderType] : "—"} detail={form.voucherNumber ? `Voucher ${form.voucherNumber}` : undefined} />
          <Fact label="Expected delivery" value={form.expectedDelivery ? formatDate(form.expectedDelivery) : "Not set"}
            detail={form.overdue ? "Overdue" : undefined} warn={form.overdue} />
        </div>
        <div className="mt-5 grid grid-cols-1 gap-4 md:grid-cols-3">
          <Input label="Invoice or delivery note number" required value={invoiceNumber} maxLength={100}
            placeholder="As printed on the supplier's paperwork" onChange={(e) => setInvoiceNumber(e.target.value)} />
          <Input label="Checked by" value={checkedBy} maxLength={200} placeholder="The second person who counted it (optional)" onChange={(e) => setCheckedBy(e.target.value)} />
          <div>
            <p className="mb-1.5 text-[13px] font-medium text-text-primary">Received by</p>
            <p className="flex min-h-11 items-center text-[14px]">{user ? `${user.firstName} ${user.lastName}` : "You"}<span className="ml-1.5 text-[12.5px] text-text-secondary">(you)</span></p>
          </div>
        </div>
      </Card>

      <Card className="mb-4 p-0">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border-subtle px-5 py-4">
          <div>
            <h2 className="text-[15px] font-semibold text-text-primary">Products · {owedLines.length} still owed</h2>
            <p className="text-[13px] text-text-secondary">Enter each batch that arrived. Leave a product empty if it isn&rsquo;t in this delivery.</p>
          </div>
          <Button size="md" variant="secondary" icon={<ClipboardCheck className="size-4" aria-hidden />} disabled={owedLines.every((l) => (drafts[l.lineId] ?? []).length > 0)}
            onClick={() => setDrafts((current) => fillOwed(form, current))}>
            Receive everything owed
          </Button>
        </div>
        <ul className="divide-y divide-border-subtle">
          {form.lines.map((line) => (
            <LineEditor key={line.lineId} line={line} batches={drafts[line.lineId] ?? []} today={today}
              lineProblem={problems.lines[line.lineId]} batchProblems={problems.batches}
              onChange={(update) => setLine(line.lineId, update)} />
          ))}
        </ul>
      </Card>

      <Card className="sticky bottom-3 z-10 flex flex-wrap items-center justify-between gap-4 p-5 shadow-lg">
        <dl className="flex flex-wrap gap-x-8 gap-y-2">
          <div><dt className="text-[12px] text-text-secondary">Products</dt><dd className="text-[18px] font-semibold tabular-nums">{sums.lines}</dd></div>
          <div><dt className="text-[12px] text-text-secondary">Packs kept</dt><dd className="text-[18px] font-semibold tabular-nums">{sums.kept.toLocaleString("en-US")}</dd></div>
          <div><dt className="text-[12px] text-text-secondary">Rejected</dt><dd className={clsx("text-[18px] font-semibold tabular-nums", sums.rejected > 0 && "text-critical-600")}>{sums.rejected.toLocaleString("en-US")}</dd></div>
          <div><dt className="text-[12px] text-text-secondary">Value (order prices)</dt><dd className="text-[18px] font-semibold tabular-nums text-text-accent">{formatRands(sums.value)}</dd></div>
        </dl>
        <div className="flex flex-wrap gap-3">
          <Button variant="secondary" onClick={() => navigate(`/app/pharmacy/purchase-orders/${form.orderId}`)}>Back to the order</Button>
          <Button icon={<PackageCheck className="size-4" aria-hidden />} onClick={review}>Review GRN</Button>
        </div>
      </Card>

      <Modal
        open={reviewing}
        size="xl"
        title={`Post the GRN for ${form.number}?`}
        onClose={() => setReviewing(false)}
        dismissible={!post.isPending}
        footer={
          <>
            <Button variant="secondary" disabled={post.isPending} onClick={() => setReviewing(false)}>Back</Button>
            <Button icon={<PackageCheck className="size-4" aria-hidden />} loading={post.isPending} onClick={() => post.mutate()}>Post GRN</Button>
          </>
        }
      >
        <p className="mb-3 text-[14px] text-text-secondary">
          {sums.kept} {sums.kept === 1 ? "pack goes" : "packs go"} on the shelf at {form.clinic} now{sums.rejected > 0 ? `; ${sums.rejected} rejected ${sums.rejected === 1 ? "pack is" : "packs are"} recorded and stay owed` : ""}. Invoice {invoiceNumber.trim()}.
        </p>
        <div className="relative overflow-x-auto rounded-xl border border-border-subtle">
          <table className="w-full min-w-[34rem] text-[13.5px]" aria-label="GRN review">
            <thead>
              <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                <th scope="col" className="px-4 py-2">Product</th>
                <th scope="col" className="px-3 py-2 text-right">Batches</th>
                <th scope="col" className="px-3 py-2 text-right">Kept</th>
                <th scope="col" className="px-3 py-2 text-right">Rejected</th>
                <th scope="col" className="px-4 py-2 text-right">Still owed after</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border-subtle">
              {form.lines.filter((l) => (drafts[l.lineId] ?? []).length > 0).map((line) => {
                const t = tally(drafts[line.lineId]);
                return (
                  <tr key={line.lineId}>
                    <td className="px-4 py-2">{line.productName}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{drafts[line.lineId].length}</td>
                    <td className="px-3 py-2 text-right tabular-nums font-semibold">{t.kept}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{t.rejected}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{line.owedPacks - t.kept}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </Modal>
    </div>
  );
}

function Fact({ label, value, detail, warn }: { label: string; value: string; detail?: string; warn?: boolean }) {
  return (
    <div className="rounded-xl bg-surface-sunken px-4 py-3">
      <p className="text-[12px] text-text-secondary">{label}</p>
      <p className="text-[14px] font-semibold text-text-primary">{value}</p>
      {detail && <p className={clsx("mt-0.5 text-[12.5px]", warn ? "font-semibold text-warning-600" : "text-text-secondary")}>{detail}</p>}
    </div>
  );
}

interface LineEditorProps {
  line: ReceiveFormLine;
  batches: BatchDraft[];
  today: string;
  lineProblem?: string;
  batchProblems: Record<string, string[]>;
  onChange: (update: (batches: BatchDraft[]) => BatchDraft[]) => void;
}

function LineEditor({ line, batches, today, lineProblem, batchProblems, onChange }: LineEditorProps) {
  const t = tally(batches);
  const done = line.owedPacks === 0;
  const setBatch = (key: string, patch: Partial<BatchDraft>) => onChange((current) => current.map((b) => (b.key === key ? { ...b, ...patch } : b)));
  return (
    <li className={clsx("px-5 py-4", done && "opacity-70")} aria-label={line.productName}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <p className="font-medium text-text-primary">{line.productName}</p>
          <p className="text-[12.5px] text-text-secondary">
            {line.productCode && <span className="font-mono">{line.productCode} · </span>}
            {line.unitsPerPack > 1 ? `${line.unitsPerPack} per pack` : "sold singly"} · approved {line.approvedPacks} · received so far {line.receivedPacks}
            {line.coldChain && <span className="ml-1.5 inline-flex items-center gap-1 font-semibold text-text-accent"><Thermometer className="size-3.5" aria-hidden />cold chain</span>}
          </p>
        </div>
        <div className="flex items-center gap-2">
          {done ? <StatusPill tone="success">Received in full</StatusPill> : <StatusPill tone="warning">{`${line.owedPacks} owed`}</StatusPill>}
          {batches.length > 0 && !done && (
            <span className={clsx("text-[13px] font-semibold tabular-nums", lineProblem ? "text-critical-600" : "text-text-primary")}>Keeping {t.kept} of {line.owedPacks}</span>
          )}
        </div>
      </div>
      {!done && batches.length === 0 && (
        <div className="mt-3 flex flex-wrap items-center gap-3 text-[13px] text-text-secondary">
          <span>Not in this delivery.</span>
          <Button size="md" variant="secondary" icon={<Plus className="size-4" aria-hidden />} onClick={() => onChange(() => [blankBatch(line.owedPacks)])}>It arrived</Button>
        </div>
      )}
      {batches.map((batch, index) => (
        <BatchEditor key={batch.key} line={line} batch={batch} index={index} today={today} problems={batchProblems[batch.key] ?? []}
          onChange={(patch) => setBatch(batch.key, patch)} onRemove={() => onChange((current) => current.filter((b) => b.key !== batch.key))} />
      ))}
      {batches.length > 0 && (
        <div className="mt-3 flex flex-wrap items-center gap-3">
          <Button size="md" variant="ghost" icon={<Plus className="size-4" aria-hidden />} disabled={batches.length >= 20}
            onClick={() => onChange((current) => [...current, blankBatch(Math.max(line.owedPacks - tally(current).kept, 0))])}>
            Another batch
          </Button>
          {lineProblem && <p role="alert" className="text-[12.5px] font-medium text-critical-600">{lineProblem}</p>}
        </div>
      )}
    </li>
  );
}

interface BatchEditorProps {
  line: ReceiveFormLine;
  batch: BatchDraft;
  index: number;
  today: string;
  problems: string[];
  onChange: (patch: Partial<BatchDraft>) => void;
  onRemove: () => void;
}

function BatchEditor({ line, batch, index, today, problems, onChange, onRemove }: BatchEditorProps) {
  const label = (field: string) => `${field} (batch ${index + 1}, ${line.productName})`;
  return (
    <div className={clsx("mt-3 rounded-xl border px-4 py-3", problems.length > 0 ? "border-danger-500/60" : "border-border-subtle")}>
      <div className="flex items-center justify-between gap-2">
        <p className="text-[12.5px] font-semibold uppercase tracking-wide text-text-secondary">Batch {index + 1}</p>
        <button type="button" onClick={onRemove} aria-label={label("Remove")}
          className="inline-flex min-h-9 items-center gap-1.5 rounded-lg px-2 text-[13px] text-text-secondary hover:bg-surface-sunken hover:text-critical-600 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400">
          <Trash2 className="size-4" aria-hidden />Remove
        </button>
      </div>
      <div className="mt-2 grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
        <Input label="Batch number" required={line.expiryTracked} value={batch.lotNumber} maxLength={100} aria-label={label("Batch number")}
          placeholder="Scan or type" onChange={(e) => onChange({ lotNumber: e.target.value })} />
        <Input label="Expiry date" type="date" required={line.expiryTracked} min={today} value={batch.expiryDate} aria-label={label("Expiry date")}
          onChange={(e) => onChange({ expiryDate: e.target.value })} />
        <Input label="Packs delivered" required inputMode="numeric" value={batch.packs} aria-label={label("Packs delivered")}
          hint={line.unitsPerPack > 1 && batch.packs ? `${(Number(batch.packs) || 0) * line.unitsPerPack} units` : undefined}
          onChange={(e) => onChange({ packs: e.target.value.replace(/[^\d]/g, "").slice(0, 5) })} />
        <Input label="Invoice price per pack (R)" inputMode="decimal" value={batch.invoicePackCost} aria-label={label("Invoice price per pack")}
          placeholder={formatRands(line.packCost).replace("R ", "")} hint={`Order price ${formatRands(line.packCost)}`}
          onChange={(e) => onChange({ invoicePackCost: e.target.value.replace(/[^\d.]/g, "") })} />
      </div>
      {line.coldChain && (
        <div className="mt-3 grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
          <Input label="Temperature on arrival (°C)" required inputMode="decimal" value={batch.temperatureC} aria-label={label("Temperature")}
            hint="Must be 2-8 °C." onChange={(e) => onChange({ temperatureC: e.target.value.replace(/[^\d.-]/g, "").slice(0, 5) })} />
          <div className="flex items-end"><CheckField label="Cold box intact" checked={batch.coldBoxIntact} onChange={(checked) => onChange({ coldBoxIntact: checked })} /></div>
        </div>
      )}
      {line.serialTracked && (
        <div className="mt-3 flex flex-col gap-1.5">
          <label className="text-[13px] font-medium text-text-primary" htmlFor={`${batch.key}-serials`}>Serial numbers (one per line)</label>
          <textarea id={`${batch.key}-serials`} rows={3} value={batch.serialNumbers} onChange={(e) => onChange({ serialNumbers: e.target.value })}
            className="w-full rounded-lg border border-border-strong bg-surface-raised px-3.5 py-2.5 text-[14px] text-text-primary focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-400/40" />
        </div>
      )}
      <div className="mt-3">
        <CheckField label="Problem with this batch" hint="Damaged, short, the wrong item, expiring too soon, or a cold-chain breach. Rejected packs are recorded and not stocked."
          checked={batch.problem} onChange={(checked) => onChange({ problem: checked })} />
      </div>
      {batch.problem && (
        <div className="mt-2 grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
          <Input label="Packs rejected" inputMode="numeric" value={batch.rejectedPacks} aria-label={label("Packs rejected")} placeholder="0"
            onChange={(e) => onChange({ rejectedPacks: e.target.value.replace(/[^\d]/g, "").slice(0, 5) })} />
          <Select label="What was wrong" required value={batch.rejectReason} placeholder="Choose"
            onChange={(e) => onChange({ rejectReason: e.target.value as RejectReason | "" })}
            options={REJECT_REASONS.map((r) => ({ value: r, label: REJECT_LABEL[r] }))} />
          <div className="sm:col-span-2">
            <Input label="Note" value={batch.rejectNote} maxLength={300} placeholder="What you saw, for the supplier" onChange={(e) => onChange({ rejectNote: e.target.value })} />
          </div>
        </div>
      )}
      {problems.length > 0 && (
        <ul role="alert" className="mt-2 list-disc pl-5 text-[12.5px] font-medium text-critical-600">{problems.map((p) => <li key={p}>{p}</li>)}</ul>
      )}
    </div>
  );
}
