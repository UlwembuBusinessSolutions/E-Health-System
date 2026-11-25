import { useState } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { AlertTriangle } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { ApiError } from "@/shared/api/client";
import { listDemanders } from "@/shared/api/pharmacyDemanders";
import {
  createRequisition,
  getRequisition,
  getRequisitionForm,
  listRequisitions,
  updateRequisition,
  type RequisitionDetail,
  type RequisitionPriority,
} from "@/shared/api/pharmacyRequisitions";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { StatusPill } from "@/shared/components/StatusPill";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { StaleNotice } from "@/pharmacy/components/StaleNotice";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { useUnsavedChangesGuard } from "@/pharmacy/lib/useUnsavedChangesGuard";
import { RequisitionItems } from "./RequisitionItems";
import { PRIORITY_LABEL, formatRands, nextDueText, scheduleText } from "./requisitionLabels";
import {
  blankForm,
  formFromDetail,
  lineFromProduct,
  needsScheduleReason,
  toPayload,
  totalValue,
  validate,
  type RequisitionForm,
} from "./requisitionForm";

const PRIORITIES: RequisitionPriority[] = ["ROUTINE", "URGENT", "EMERGENCY"];

/** New requisition, or a draft being finished (Tshwane's Add Requisition). */
export function RequisitionFormPage() {
  const { requisitionId } = useParams<{ requisitionId: string }>();
  const existing = useQuery({
    queryKey: pharmacyKeys.requisitions.detail(requisitionId ?? ""),
    queryFn: () => getRequisition(requisitionId as string),
    enabled: !!requisitionId,
  });
  if (requisitionId && existing.isLoading) return <Card className="p-0"><SkeletonRows rows={6} /></Card>;
  if (requisitionId && existing.isError) return <ErrorState message={describeError(existing.error)} onRetry={() => void existing.refetch()} />;
  if (existing.data && existing.data.status !== "DRAFT") {
    return (
      <Card className="p-6 text-[14px]">
        {existing.data.number} has been submitted and can't be edited.{" "}
        <Link className="font-semibold text-text-accent hover:underline" to={`/app/pharmacy/requisitions/${existing.data.id}`}>Open it</Link>
      </Card>
    );
  }
  return <RequisitionEditor key={existing.data?.version ?? "new"} draft={existing.data ?? null} />;
}

function RequisitionEditor({ draft }: { draft: RequisitionDetail | null }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const { user } = useAuth();
  const [searchParams] = useSearchParams();
  const initial = draft ? formFromDetail(draft) : blankForm(searchParams.get("demanderId") ?? "");
  const [form, setForm] = useState<RequisitionForm>(initial);
  const [saved, setSaved] = useState(JSON.stringify(initial));
  const [version, setVersion] = useState(draft?.version ?? 0);
  const [problems, setProblems] = useState<string[]>([]);
  const [stale, setStale] = useState<string | null>(null);
  const changed = JSON.stringify(form) !== saved;
  useUnsavedChangesGuard(changed, "You have unsaved changes to this requisition. Leave without saving?");

  const demanders = useQuery({
    queryKey: pharmacyKeys.demanders.list({ status: "active" }),
    queryFn: () => listDemanders({ status: "active" }),
    enabled: !draft,
  });
  const options = useQuery({
    queryKey: pharmacyKeys.requisitions.form(form.demanderId),
    queryFn: () => getRequisitionForm(form.demanderId),
    enabled: !!form.demanderId,
  });
  const last = useQuery({
    queryKey: pharmacyKeys.requisitions.list({ demanderId: form.demanderId, last: true }),
    queryFn: () => listRequisitions({ demanderId: form.demanderId, size: 10 }),
    enabled: !!form.demanderId,
    select: (page) => page.items.find((r) => r.status !== "DRAFT" && r.status !== "CANCELLED") ?? null,
  });
  const opts = options.data;

  const save = useMutation({
    mutationFn: (submit: boolean) =>
      draft ? updateRequisition(draft.id, toPayload(form, submit), version) : createRequisition(toPayload(form, submit)),
    onSuccess: (detail, submit) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.requisitions.all });
      setSaved(JSON.stringify(form));
      setVersion(detail.version);
      if (submit) {
        showToast(`${detail.number} sent for approval.`, "success");
        navigate(`/app/pharmacy/requisitions/${detail.id}`, { replace: true });
      } else {
        showToast(`${detail.number} saved as a draft.`, "success");
        if (!draft) navigate(`/app/pharmacy/requisitions/${detail.id}/edit`, { replace: true });
      }
    },
    onError: (error) => {
      if (error instanceof ApiError && error.fieldErrors?.conflict === "stale") return setStale(error.message);
      setProblems([describeError(error, "The requisition couldn't be saved.")]);
    },
  });

  async function reload() {
    if (!draft) return;
    const fresh = await queryClient.fetchQuery({ queryKey: pharmacyKeys.requisitions.detail(draft.id), queryFn: () => getRequisition(draft.id) });
    const next = formFromDetail(fresh);
    setForm(next);
    setSaved(JSON.stringify(next));
    setVersion(fresh.version);
    setStale(null);
  }

  /** Saves the draft, or submits it for approval, once the form passes its checks. */
  function send(forApproval: boolean) {
    const found = validate(form, opts, forApproval);
    setProblems(found);
    if (found.length === 0) save.mutate(forApproval);
  }

  async function copyLast() {
    if (!last.data) return;
    const previous = await getRequisition(last.data.id);
    const byId = new Map(opts?.authorisedItems.map((item) => [item.productId, item]) ?? []);
    const chosen = new Set(form.lines.map((l) => l.productId));
    const added = previous.lines.filter((l) => !chosen.has(l.productId)).map((l) => {
      const item = byId.get(l.productId);
      return item ? lineFromProduct(item, l.requested) : {
        productId: l.productId, code: l.code, name: l.name, unit: l.unit, wardHas: l.wardHas, min: l.min, max: l.max,
        suggested: null, unitCost: l.unitCost, quantity: String(l.requested), reason: "",
      };
    });
    setForm((current) => ({ ...current, lines: [...current.lines, ...added] }));
    showToast(`Copied ${added.length} item${added.length === 1 ? "" : "s"} from ${previous.number}.`, "success");
  }

  const value = totalValue(form);
  const max = opts?.demander.maxValue ?? 0;
  const budgetLeft = opts?.costCentre?.remaining ?? null;
  return (
    <div>
      <p className="mb-1.5 text-[13px]"><Link to="/app/pharmacy/requisitions" className="text-text-accent hover:underline">Requisitions</Link><span className="text-text-secondary"> / {draft ? draft.number : "New"}</span></p>
      <PageHeader
        title={draft ? `Draft ${draft.number}` : "New requisition"}
        description="Ask the store for stock. It's numbered when you first save it."
        action={<StatusPill tone="neutral">{changed ? "Unsaved changes" : draft ? "Draft saved" : "Not saved yet"}</StatusPill>}
      />
      {stale && <StaleNotice message={stale} onReload={() => void reload()} />}
      {problems.length > 0 && (
        <div role="alert" className="mb-4 rounded-lg border border-danger-500/40 bg-danger-50 px-4 py-3 text-[13.5px] text-danger-600">
          <ul className="list-disc pl-5">{problems.map((p) => <li key={p}>{p}</li>)}</ul>
        </div>
      )}

      <Card className="mb-4 p-5 sm:p-6">
        <h2 className="mb-4 text-[15px] font-semibold text-text-primary">Who is asking</h2>
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-4">
          {draft ? (
            <div>
              <p className="mb-1.5 text-[13px] font-medium text-text-primary">Demander</p>
              <p className="flex min-h-11 items-center text-[14px]">{draft.demander.name} · {draft.demander.code}</p>
            </div>
          ) : (
            <Select
              label="Demander"
              required
              value={form.demanderId}
              onChange={(e) => setForm({ ...blankForm(e.target.value), requiredBy: form.requiredBy })}
              options={(demanders.data ?? []).map((d) => ({ value: d.id, label: `${d.name} · ${d.code} (${d.clinicName})` }))}
            />
          )}
          <fieldset>
            <legend className="mb-1.5 text-[13px] font-medium text-text-primary">Priority <span className="text-danger-500">*</span></legend>
            <div className="inline-flex overflow-hidden rounded-lg border border-border-strong" role="radiogroup" aria-label="Priority">
              {PRIORITIES.map((priority) => {
                const blocked = priority !== "ROUTINE" && !!opts && !opts.demander.allowUrgent;
                return (
                  <button
                    key={priority}
                    type="button"
                    role="radio"
                    aria-checked={form.priority === priority}
                    disabled={blocked}
                    title={blocked ? `${opts?.demander.name} can't send urgent requisitions` : undefined}
                    onClick={() => setForm({ ...form, priority })}
                    className={clsx(
                      "min-h-11 border-r border-border-strong px-3.5 text-[13.5px] font-medium last:border-r-0 disabled:cursor-not-allowed disabled:opacity-50",
                      form.priority === priority ? "bg-brand-500 text-white" : "bg-surface-raised text-text-primary hover:bg-surface-sunken",
                    )}
                  >
                    {PRIORITY_LABEL[priority]}
                  </button>
                );
              })}
            </div>
          </fieldset>
          <Input label="Required by" required type="date" value={form.requiredBy} onChange={(e) => setForm({ ...form, requiredBy: e.target.value })} />
          <div>
            <p className="mb-1.5 text-[13px] font-medium text-text-primary">Requested by</p>
            <p className="flex min-h-11 items-center text-[14px]">{draft?.requestedByName ?? `${user?.firstName ?? ""} ${user?.lastName ?? ""}`} <span className="ml-1.5 text-[12.5px] text-text-secondary">(you)</span></p>
          </div>
        </div>

        {opts && (
          <>
            <div className="mt-5 grid grid-cols-1 gap-3 md:grid-cols-3">
              <div className="rounded-xl bg-surface-sunken px-4 py-3">
                <p className="text-[12px] text-text-secondary">Store · cost centre</p>
                <p className="text-[14px] font-semibold text-text-primary">{opts.storeName ?? "—"} · {opts.costCentre ? `${opts.costCentre.accountNumber} ${opts.costCentre.name}` : "No cost centre"}</p>
              </div>
              <div className="rounded-xl bg-surface-sunken px-4 py-3">
                <p className="text-[12px] text-text-secondary">Budget left this year</p>
                <p className="text-[14px] font-semibold text-text-primary">
                  {budgetLeft === null ? "No budget set" : `${formatRands(budgetLeft)} of ${formatRands(opts.costCentre?.annualBudget ?? null)}`}
                </p>
              </div>
              <div className="rounded-xl bg-surface-sunken px-4 py-3">
                <p className="text-[12px] text-text-secondary">{opts.demander.name}'s rules</p>
                <div className="mt-1 flex flex-wrap gap-1.5">
                  {opts.demander.restrictItems && <StatusPill tone="neutral">Authorised items only</StatusPill>}
                  <StatusPill tone="neutral">{scheduleText(opts.demander.frequency, opts.demander.day)}</StatusPill>
                  {max > 0 && <StatusPill tone="neutral">{`Max ${formatRands(max)}`}</StatusPill>}
                  {opts.demander.requireAuthorisation && <StatusPill tone="neutral">Pharmacist approves</StatusPill>}
                </div>
              </div>
            </div>
            {needsScheduleReason(form, opts) && (
              <div role="status" className="mt-4 flex gap-3 rounded-xl bg-warning-50 px-4 py-3.5 text-warning-600">
                <AlertTriangle className="mt-0.5 size-5 shrink-0" aria-hidden />
                <div className="min-w-0 flex-1">
                  <p className="text-[14px] font-semibold">Today isn't {opts.demander.name}'s requisition day</p>
                  <p className="mb-2.5 text-[13px]">The next is {nextDueText(opts.schedule.nextDue)}. Say why it can't wait; the approver sees it. Urgent and emergency requisitions don't need this.</p>
                  <Input label="Reason for sending it now" required value={form.offScheduleReason} maxLength={500} onChange={(e) => setForm({ ...form, offScheduleReason: e.target.value })} />
                </div>
              </div>
            )}
          </>
        )}
      </Card>

      <Card className="mb-4 p-5 sm:p-6">
        <h2 className="mb-4 text-[15px] font-semibold text-text-primary">Items · {form.lines.length}</h2>
        {!form.demanderId ? (
          <p className="text-[13.5px] text-text-secondary">Choose the demander first; its authorised items and stock appear here.</p>
        ) : options.isLoading ? (
          <SkeletonRows rows={3} />
        ) : options.isError ? (
          <ErrorState message={describeError(options.error)} onRetry={() => void options.refetch()} />
        ) : opts ? (
          <RequisitionItems
            options={opts}
            lines={form.lines}
            onChange={(update) => setForm((current) => ({ ...current, lines: update(current.lines) }))}
            lastRequisition={last.data ? { number: last.data.number, onCopy: () => void copyLast() } : null}
          />
        ) : null}
      </Card>

      <Card className="flex flex-wrap items-center justify-between gap-4 p-5">
        <dl className="flex flex-wrap gap-x-8 gap-y-2">
          <div><dt className="text-[12px] text-text-secondary">Items</dt><dd className="text-[18px] font-semibold tabular-nums">{form.lines.length}</dd></div>
          <div><dt className="text-[12px] text-text-secondary">Value</dt><dd className="text-[18px] font-semibold tabular-nums">{formatRands(value)}</dd></div>
          {max > 0 && (
            <div><dt className="text-[12px] text-text-secondary">Ward limit</dt>
              <dd className={clsx("text-[14px] font-semibold", value > max ? "text-danger-600" : "text-success-600")}>{value > max ? `Above ${formatRands(max)}` : `Within ${formatRands(max)}`}</dd></div>
          )}
          {budgetLeft !== null && (
            <div><dt className="text-[12px] text-text-secondary">Budget after</dt><dd className="text-[14px] font-semibold tabular-nums">{formatRands(budgetLeft - value)}</dd></div>
          )}
        </dl>
        <div className="flex flex-col items-end gap-1.5">
          <div className="flex flex-wrap gap-3">
            <Button variant="secondary" loading={save.isPending && save.variables === false} disabled={save.isPending} onClick={() => send(false)}>Save draft</Button>
            <Button loading={save.isPending && save.variables === true} disabled={save.isPending} onClick={() => send(true)}>Submit for approval</Button>
          </div>
          <p className="text-[12.5px] text-text-secondary">The clinic's pharmacists are emailed to approve it.</p>
        </div>
      </Card>
    </div>
  );
}
