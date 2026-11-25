import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { Check, Printer } from "lucide-react";
import { ApiError } from "@/shared/api/client";
import {
  approveRequisition,
  cancelRequisition,
  closeRequisitionRest,
  declineRequisition,
  getRequisition,
  type RequisitionDetail,
  type RequisitionLineView,
} from "@/shared/api/pharmacyRequisitions";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { StatusPill } from "@/shared/components/StatusPill";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ConfirmDialog } from "@/pharmacy/components/ConfirmDialog";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { Modal } from "@/pharmacy/components/Modal";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { StaleNotice } from "@/pharmacy/components/StaleNotice";
import { formatDate, formatDateTime, pluralise } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { RequisitionPrint } from "./RequisitionPrint";
import { PRIORITY_LABEL, PRIORITY_TONE, STATUS_TONE, formatRands, scheduleText, statusText } from "./requisitionLabels";

type Dialog = "decline" | "close" | "cancel" | null;

/** One requisition: its progress, lines, issue notes and history, and the review (Tshwane's Requisition Fulfillment). */
export function RequisitionDetailPage() {
  const { requisitionId } = useParams<{ requisitionId: string }>();
  const query = useQuery({
    queryKey: pharmacyKeys.requisitions.detail(requisitionId as string),
    queryFn: () => getRequisition(requisitionId as string),
  });
  if (query.isLoading) return <Card className="p-0"><SkeletonRows rows={8} /></Card>;
  if (query.isError || !query.data) return <ErrorState message={describeError(query.error)} onRetry={() => void query.refetch()} />;
  return <RequisitionView key={query.data.version} requisition={query.data} />;
}

function RequisitionView({ requisition: r }: { requisition: RequisitionDetail }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const [dialog, setDialog] = useState<Dialog>(null);
  const [reason, setReason] = useState("");
  const [stale, setStale] = useState<string | null>(null);
  const deciding = r.status === "SUBMITTED" && r.actions.canDecide;
  const [approved, setApproved] = useState<Record<string, string>>(() =>
    Object.fromEntries(r.lines.map((l) => [l.id, String(l.requested)])));
  const [notes, setNotes] = useState<Record<string, string>>({});

  const onDone = (detail: RequisitionDetail, message: string) => {
    queryClient.setQueryData(pharmacyKeys.requisitions.detail(detail.id), detail);
    void queryClient.invalidateQueries({ queryKey: pharmacyKeys.requisitions.all });
    setDialog(null);
    setReason("");
    showToast(message, "success");
  };
  const onFail = (error: unknown) => {
    if (error instanceof ApiError && error.fieldErrors?.conflict === "stale") {
      setDialog(null);
      return setStale(error.message);
    }
    showToast(describeError(error), "error");
  };

  const approve = useMutation({
    mutationFn: () => approveRequisition(r.id, r.lines.map((l) => ({
      lineId: l.id, quantity: Number(approved[l.id] ?? 0), note: notes[l.id]?.trim() || null,
    })), r.version),
    onSuccess: (detail) => onDone(detail, `${detail.number} approved. ${detail.requestedByName} has been emailed.`),
    onError: onFail,
  });
  const decline = useMutation({
    mutationFn: () => declineRequisition(r.id, reason.trim(), r.version),
    onSuccess: (detail) => onDone(detail, `${detail.number} declined. ${detail.requestedByName} has been emailed.`),
    onError: onFail,
  });
  const close = useMutation({
    mutationFn: () => closeRequisitionRest(r.id, reason.trim(), r.version),
    onSuccess: (detail) => onDone(detail, `The rest of ${detail.number} is closed.`),
    onError: onFail,
  });
  const cancel = useMutation({
    mutationFn: () => cancelRequisition(r.id, r.version),
    onSuccess: (detail) => onDone(detail, `${detail.number} cancelled.`),
    onError: onFail,
  });

  const approvedLines = r.lines.filter((l) => Number(approved[l.id] ?? 0) > 0);
  const approvedValue = r.lines.reduce((sum, l) => sum + Number(approved[l.id] ?? 0) * l.unitCost, 0);
  const approvalInvalid = r.lines.some((l) => {
    const n = Number(approved[l.id]);
    return approved[l.id] === "" || !Number.isInteger(n) || n < 0 || n > l.requested;
  }) || approvedLines.length === 0;
  const issuedAnything = r.lines.some((l) => l.issued > 0);
  const owed = r.lines.reduce((sum, l) => sum + l.outstanding, 0);

  return (
    <div>
      <p className="mb-1.5 text-[13px]"><Link to="/app/pharmacy/requisitions" className="text-text-accent hover:underline">Requisitions</Link><span className="text-text-secondary"> / {r.number}</span></p>
      <div className="mb-5 flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 className="text-[22px] font-semibold text-text-primary"><span className="font-mono text-[20px]">{r.number}</span> · {r.demander.name}</h1>
            <StatusPill tone={STATUS_TONE[r.status]}>{statusText(r.status, !!r.closeReason, issuedAnything)}</StatusPill>
            <StatusPill tone={PRIORITY_TONE[r.priority]}>{PRIORITY_LABEL[r.priority]}</StatusPill>
          </div>
          <p className="mt-1 text-[14px] text-text-secondary">
            Requested by {r.requestedByName}{r.submittedAt ? ` on ${formatDateTime(r.submittedAt)}` : ""} · required by {formatDate(r.requiredBy)}
          </p>
        </div>
        <div className="flex flex-wrap gap-2.5">
          <Button variant="secondary" icon={<Printer className="size-4" aria-hidden />} onClick={() => window.print()}>Print</Button>
          {r.actions.canEdit && <Button variant="secondary" onClick={() => navigate(`/app/pharmacy/requisitions/${r.id}/edit`)}>Edit draft</Button>}
          {r.actions.canCancel && <Button variant="secondary" onClick={() => setDialog("cancel")}>Cancel requisition</Button>}
          {r.actions.canClose && <Button variant="secondary" onClick={() => { setReason(""); setDialog("close"); }}>Close the rest…</Button>}
          {r.actions.canIssue && <Button onClick={() => navigate(`/app/pharmacy/requisitions/${r.id}/issue`)}>{r.status === "PART_ISSUED" ? "Issue the rest" : "Issue"}</Button>}
        </div>
      </div>

      {stale && <StaleNotice message={stale} onReload={() => { setStale(null); void queryClient.invalidateQueries({ queryKey: pharmacyKeys.requisitions.detail(r.id) }); }} />}
      {r.status === "SUBMITTED" && !r.actions.canDecide && r.actions.decideBlockedReason && (
        <p role="note" className="mb-4 rounded-lg border border-border-strong bg-surface-sunken px-4 py-3 text-[13.5px] text-text-primary">{r.actions.decideBlockedReason}</p>
      )}
      {r.actions.storeCounting && r.status !== "ISSUED" && (
        <p role="note" className="mb-4 rounded-lg border border-warning-500/40 bg-warning-50 px-4 py-3 text-[13.5px] text-warning-600">
          A stock count is open on {r.storeName}. Issuing from it waits until the count is posted or cancelled.
        </p>
      )}

      <Card className="mb-4 p-5">
        <Progress requisition={r} />
        <div className="mt-4 grid grid-cols-1 gap-3 md:grid-cols-2 xl:grid-cols-4">
          <Fact label="Store" value={`${r.storeName ?? "—"} · ${r.clinicName ?? ""}`} />
          <Fact label="Cost centre" value={r.costCentre ? `${r.costCentre.accountNumber} · ${r.costCentre.name}` : "None"} />
          <Fact label="Budget left" value={r.costCentre?.remaining == null ? "No budget set" : formatRands(r.costCentre.remaining)} />
          <Fact label={`${r.demander.name}'s schedule`} value={scheduleText(r.demander.frequency, r.demander.day)} />
        </div>
        {r.offScheduleReason && (
          <p className="mt-3 rounded-lg bg-warning-50 px-4 py-2.5 text-[13.5px] text-warning-600">Sent off schedule: “{r.offScheduleReason}”</p>
        )}
        {r.declineReason && <p className="mt-3 rounded-lg bg-danger-50 px-4 py-2.5 text-[13.5px] text-danger-600">Declined by {r.decidedByName}: “{r.declineReason}”</p>}
        {r.closeReason && <p className="mt-3 rounded-lg bg-surface-sunken px-4 py-2.5 text-[13.5px] text-text-primary">Rest closed by {r.closedByName}: “{r.closeReason}”</p>}
      </Card>

      <Card className="mb-4 p-0">
        <div className="flex flex-wrap items-center justify-between gap-3 px-5 pb-2 pt-4">
          <h2 className="text-[15px] font-semibold text-text-primary">{deciding ? "What the ward asked for" : "Lines"}</h2>
          {deciding && (
            <Button variant="ghost" onClick={() => setApproved(Object.fromEntries(r.lines.map((l) => [l.id, String(l.requested)])))}>
              Approve all as requested
            </Button>
          )}
        </div>
        <div className="overflow-x-auto">
          {deciding ? (
            <ApprovalTable
              lines={r.lines}
              approved={approved}
              notes={notes}
              onApprovedChange={(lineId, quantity) => setApproved((current) => ({ ...current, [lineId]: quantity }))}
              onNoteChange={(lineId, note) => setNotes((current) => ({ ...current, [lineId]: note }))}
            />
          ) : (
            <LinesTable lines={r.lines} />
          )}
        </div>
        {deciding && (
          <p className="px-5 pb-4 pt-2 text-[12.5px] text-text-secondary">
            Set a line to 0 to leave it out. It stays on the requisition as “not approved”, with your note, so the ward knows why.
          </p>
        )}
      </Card>

      {deciding && (
        <Card className="mb-4 flex flex-wrap items-center justify-between gap-4 p-5">
          <div>
            <h2 className="text-[15px] font-semibold text-text-primary">Your decision</h2>
            <p className="text-[13.5px] text-text-secondary">
              Approving {approvedLines.length} of {pluralise(r.lines.length, "line")} · {formatRands(approvedValue)} of {formatRands(r.requestedValue)} asked. {r.requestedByName} is emailed either way.
            </p>
          </div>
          <div className="flex flex-wrap gap-2.5">
            <Button variant="secondary" onClick={() => { setReason(""); setDialog("decline"); }}>Decline…</Button>
            <Button icon={<Check className="size-4" aria-hidden />} disabled={approvalInvalid} loading={approve.isPending} onClick={() => approve.mutate()}>
              Approve {pluralise(approvedLines.length, "line")}
            </Button>
          </div>
        </Card>
      )}

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-5">
        <Card className="p-5 lg:col-span-3">
          <h2 className="mb-3 text-[15px] font-semibold text-text-primary">Issue notes · {r.issues.length}</h2>
          {r.issues.length === 0 ? (
            <p className="text-[13.5px] text-text-secondary">Nothing issued yet.</p>
          ) : (
            <ul className="flex flex-col gap-3">
              {r.issues.map((issue) => (
                <li key={issue.id} className="rounded-xl border border-border-subtle px-4 py-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <p className="text-[13.5px]"><span className="font-mono font-semibold">{issue.number}</span> <span className="text-text-secondary">· {formatDateTime(issue.issuedAt)} · {issue.issuedByName}{issue.collectedBy ? ` · collected by ${issue.collectedBy}` : ""}</span></p>
                    <span className="font-semibold tabular-nums">{formatRands(issue.value)}</span>
                  </div>
                  <ul className="mt-2 flex flex-col gap-1 text-[13px] text-text-primary">
                    {issue.batches.map((b, i) => (
                      <li key={i}>{b.product} · {b.quantity} · batch <span className="font-mono">{b.lotNumber}</span>{b.expiryDate ? ` · expires ${formatDate(b.expiryDate)}` : ""}</li>
                    ))}
                  </ul>
                </li>
              ))}
            </ul>
          )}
          {owed > 0 && r.status !== "SUBMITTED" && <p className="mt-3 text-[13px] font-semibold text-warning-600">{owed} still owed.</p>}
        </Card>
        <Card className="p-5 lg:col-span-2">
          <h2 className="mb-3 text-[15px] font-semibold text-text-primary">History</h2>
          <ol className="flex flex-col gap-3">
            {[...r.history].reverse().map((event, i) => (
              <li key={i} className="flex gap-2.5 text-[13px]">
                <span className={clsx("mt-1.5 size-2 shrink-0 rounded-full", event.kind === "EMAILED" ? "bg-brand-300" : event.kind === "DECLINED" || event.kind === "CANCELLED" ? "bg-danger-500" : "bg-brand-500")} aria-hidden />
                <span>
                  <span className="block font-semibold text-text-primary">{historyTitle(event.kind)}{event.actorName ? ` · ${event.actorName}` : ""}</span>
                  {event.detail && <span className="block text-text-primary">{event.detail}</span>}
                  <span className="text-text-secondary">{formatDateTime(event.at)}</span>
                </span>
              </li>
            ))}
          </ol>
        </Card>
      </div>

      <RequisitionPrint requisition={r} />

      <Modal
        open={dialog === "decline" || dialog === "close"}
        title={dialog === "decline" ? `Decline ${r.number}` : `Close what is still owed on ${r.number}`}
        onClose={() => setDialog(null)}
        dismissible={!decline.isPending && !close.isPending}
        footer={
          <>
            <Button variant="secondary" onClick={() => setDialog(null)}>Back</Button>
            <Button
              variant={dialog === "decline" ? "danger" : "primary"}
              disabled={!reason.trim()}
              loading={decline.isPending || close.isPending}
              onClick={() => (dialog === "decline" ? decline.mutate() : close.mutate())}
            >
              {dialog === "decline" ? "Decline requisition" : "Close the rest"}
            </Button>
          </>
        }
      >
        <p className="mb-3 text-[14px] text-text-secondary">
          {dialog === "decline"
            ? `${r.requestedByName} is emailed this reason.`
            : `${owed} won't be issued. ${r.requestedByName} is emailed what and why.`}
        </p>
        <Input label="Reason" required value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} autoFocus />
      </Modal>
      <ConfirmDialog
        open={dialog === "cancel"}
        title={`Cancel ${r.number}?`}
        body="It won't be approved or issued. You can raise a new requisition later."
        confirmLabel="Cancel requisition"
        cancelLabel="Keep it"
        tone="danger"
        loading={cancel.isPending}
        onConfirm={() => cancel.mutate()}
        onCancel={() => setDialog(null)}
      />
    </div>
  );
}

function historyTitle(kind: RequisitionDetail["history"][number]["kind"]): string {
  return {
    CREATED: "Created", SUBMITTED: "Submitted", APPROVED: "Approved", DECLINED: "Declined", ISSUED: "Issued",
    CLOSED: "Rest closed", CANCELLED: "Cancelled", EMAILED: "Emailed",
  }[kind];
}

function Fact({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-xl bg-surface-sunken px-4 py-3">
      <p className="text-[12px] text-text-secondary">{label}</p>
      <p className="text-[14px] font-semibold text-text-primary">{value}</p>
    </div>
  );
}

function Progress({ requisition: r }: { requisition: RequisitionDetail }) {
  const declined = r.status === "DECLINED" || r.status === "CANCELLED";
  const steps = [
    { label: "Submitted", done: !!r.submittedAt },
    { label: declined ? (r.status === "DECLINED" ? "Declined" : "Cancelled") : "Approved", done: !!r.decidedAt || declined },
    { label: r.status === "PART_ISSUED" ? "Part-issued" : "Issued", done: r.status === "ISSUED" },
  ];
  return (
    <ol aria-label="Progress" className="flex flex-wrap items-center gap-2.5">
      {steps.map((step, i) => (
        <li key={step.label} className="flex items-center gap-2.5">
          {i > 0 && <span className={clsx("h-0.5 w-8 sm:w-16", step.done ? "bg-brand-500" : "bg-border-subtle")} aria-hidden />}
          <span className={clsx(
            "grid size-6 place-items-center rounded-full border-2 text-[11px] font-bold",
            step.done ? (declined && i === 1 ? "border-danger-500 bg-danger-500 text-white" : "border-brand-500 bg-brand-500 text-white") : "border-border-strong text-text-secondary",
          )} aria-hidden>{step.done ? "✓" : i + 1}</span>
          <span className={clsx("text-[13px] font-medium", step.done ? "text-text-primary" : "text-text-secondary")}>{step.label}</span>
        </li>
      ))}
    </ol>
  );
}

function LinesTable({ lines }: { lines: RequisitionLineView[] }) {
  return (
    <table className="w-full min-w-[60rem] text-[13.5px]" aria-label="Requisition lines">
      <thead>
        <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
          <th scope="col" className="px-5 py-2.5">Product</th>
          <th scope="col" className="px-3 py-2.5 text-right">Requested</th>
          <th scope="col" className="px-3 py-2.5 text-right">Approved</th>
          <th scope="col" className="px-3 py-2.5 text-right">Issued</th>
          <th scope="col" className="px-3 py-2.5 text-right">Still owed</th>
          <th scope="col" className="px-3 py-2.5 text-right">Ward has</th>
          <th scope="col" className="px-3 py-2.5 text-right">Value</th>
          <th scope="col" className="px-5 py-2.5">Note</th>
        </tr>
      </thead>
      <tbody className="divide-y divide-border-subtle">
        {lines.map((l) => (
          <tr key={l.id} className={clsx(l.approved === 0 && "bg-surface-sunken")}>
            <td className="px-5 py-2.5"><span className="block font-medium text-text-primary">{l.name}</span><span className="font-mono text-[12px] text-text-secondary">{l.code}</span></td>
            <td className="px-3 py-2.5 text-right tabular-nums">{l.requested}</td>
            <td className="px-3 py-2.5 text-right tabular-nums">{l.approved === null ? "—" : l.approved === 0 ? "Not approved" : l.approved}</td>
            <td className="px-3 py-2.5 text-right tabular-nums">{l.issued}{l.closed > 0 && <span className="block text-[12px] text-text-secondary">{l.closed} closed</span>}</td>
            <td className={clsx("px-3 py-2.5 text-right font-semibold tabular-nums", l.outstanding > 0 && "text-warning-600")}>{l.outstanding}</td>
            <td className="px-3 py-2.5 text-right tabular-nums">{l.wardHas}</td>
            <td className="px-3 py-2.5 text-right tabular-nums">{formatRands(l.value)}</td>
            <td className="px-5 py-2.5 text-[13px] text-text-secondary">{[l.reason && `Ward: ${l.reason}`, l.approverNote && `Pharmacy: ${l.approverNote}`].filter(Boolean).join(" · ") || "—"}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

interface ApprovalTableProps {
  lines: RequisitionLineView[];
  approved: Record<string, string>;
  notes: Record<string, string>;
  onApprovedChange: (lineId: string, quantity: string) => void;
  onNoteChange: (lineId: string, note: string) => void;
}

function ApprovalTable({ lines, approved, notes, onApprovedChange, onNoteChange }: ApprovalTableProps) {
  return (
    <table className="w-full min-w-[64rem] text-[13.5px]" aria-label="Lines to approve">
      <thead>
        <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
          <th scope="col" className="px-5 py-2.5">Product</th>
          <th scope="col" className="px-3 py-2.5 text-right">Ward has</th>
          <th scope="col" className="px-3 py-2.5 text-right">Min / Max</th>
          <th scope="col" className="px-3 py-2.5 text-right">Requested</th>
          <th scope="col" className="px-3 py-2.5">In store now</th>
          <th scope="col" className="px-3 py-2.5 text-right">Approve</th>
          <th scope="col" className="px-3 py-2.5 text-right">Value</th>
          <th scope="col" className="px-5 py-2.5">Note to the ward</th>
        </tr>
      </thead>
      <tbody className="divide-y divide-border-subtle">
        {lines.map((l) => {
          const value = approved[l.id] ?? "";
          const n = Number(value);
          const invalid = value === "" || !Number.isInteger(n) || n < 0 || n > l.requested;
          return (
            <tr key={l.id} className={clsx(n === 0 && !invalid && "bg-surface-sunken")}>
              <td className="px-5 py-2.5">
                <span className="block font-medium text-text-primary">{l.name}</span>
                <span className="text-[12px] text-text-secondary">{l.reason ? `“${l.reason}”` : l.code}</span>
              </td>
              <td className="px-3 py-2.5 text-right tabular-nums">{l.wardHas}</td>
              <td className="px-3 py-2.5 text-right tabular-nums">{l.min ?? "–"} / {l.max ?? "–"}</td>
              <td className="px-3 py-2.5 text-right tabular-nums">{l.requested}</td>
              <td className="px-3 py-2.5">
                <StatusPill tone={l.inStore === 0 ? "danger" : l.inStore < l.requested ? "warning" : "success"}>
                  {l.inStore === 0 ? "None in store" : l.inStore < l.requested ? `Only ${l.inStore} in store` : `${l.inStore} in store`}
                </StatusPill>
              </td>
              <td className="px-3 py-2.5 text-right">
                <input
                  inputMode="numeric"
                  value={value}
                  aria-label={`Approve quantity for ${l.name}`}
                  aria-invalid={invalid}
                  onChange={(e) => onApprovedChange(l.id, e.target.value.replace(/\D/g, ""))}
                  className={clsx("h-10 w-20 rounded-lg border bg-surface-raised px-2.5 text-right tabular-nums focus:outline-none focus:ring-2 focus:ring-brand-200",
                    invalid ? "border-danger-500" : "border-border-strong focus:border-brand-500")}
                />
              </td>
              <td className="px-3 py-2.5 text-right font-semibold tabular-nums">{formatRands((invalid ? 0 : n) * l.unitCost)}</td>
              <td className="px-5 py-2.5">
                <input
                  value={notes[l.id] ?? ""}
                  maxLength={300}
                  aria-label={`Note for ${l.name}`}
                  placeholder={n === 0 ? "Why it isn't approved" : "Optional"}
                  onChange={(e) => onNoteChange(l.id, e.target.value)}
                  className="h-10 w-full min-w-48 rounded-lg border border-border-strong bg-surface-raised px-2.5 focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-200"
                />
              </td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}
