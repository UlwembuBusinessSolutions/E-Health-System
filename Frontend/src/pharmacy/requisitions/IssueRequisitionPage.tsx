import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { Snowflake } from "lucide-react";
import { getIssuePlan, issueRequisition, type IssuePlan } from "@/shared/api/pharmacyRequisitions";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { StatusPill } from "@/shared/components/StatusPill";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { formatDate, pluralise } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { invalidateAfterStockMovement, pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { useAttemptKey } from "@/pharmacy/lib/useAttemptKey";
import { PRIORITY_LABEL, PRIORITY_TONE } from "./requisitionLabels";

type Picks = Record<string, Record<string, string>>; // lineId -> batchId -> quantity typed

function proposed(plan: IssuePlan): Picks {
  return Object.fromEntries(plan.lines.map((line) => [line.lineId,
    Object.fromEntries(line.proposal.map((p) => [p.batchId, String(p.quantity)]))]));
}

const count = (text: string | undefined) => {
  const n = Number(text);
  return Number.isInteger(n) && n > 0 ? n : 0;
};

/** Issue an approved requisition from its store by batch (Tshwane's Create Issue). */
export function IssueRequisitionPage() {
  const { requisitionId } = useParams<{ requisitionId: string }>();
  const plan = useQuery({
    queryKey: pharmacyKeys.requisitions.plan(requisitionId as string),
    queryFn: () => getIssuePlan(requisitionId as string),
  });
  if (plan.isLoading) return <Card className="p-0"><SkeletonRows rows={8} /></Card>;
  if (plan.isError || !plan.data) return <ErrorState message={describeError(plan.error)} onRetry={() => void plan.refetch()} />;
  return <IssueForm key={plan.data.version} plan={plan.data} />;
}

function IssueForm({ plan }: { plan: IssuePlan }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const attempt = useAttemptKey();
  const [picks, setPicks] = useState<Picks>(() => proposed(plan));
  const [collectedBy, setCollectedBy] = useState("");
  const [closeRest, setCloseRest] = useState(false);
  const [closeReason, setCloseReason] = useState("");
  const [error, setError] = useState<string | null>(null);

  const issuedOn = (lineId: string) => Object.values(picks[lineId] ?? {}).reduce((sum, q) => sum + count(q), 0);
  const lineErrors = plan.lines.map((line) => {
    const total = issuedOn(line.lineId);
    if (total > line.outstanding) return `More than the ${line.outstanding} owed on ${line.name}.`;
    const over = line.lots.find((lot) => count(picks[line.lineId]?.[lot.batchId]) > lot.available);
    return over ? `Batch ${over.lotNumber} holds only ${over.available}.` : null;
  }).filter(Boolean) as string[];
  const issuingLines = plan.lines.filter((line) => issuedOn(line.lineId) > 0);
  const shortBy = plan.lines.reduce((sum, line) => sum + Math.max(0, line.outstanding - issuedOn(line.lineId)), 0);
  const blocked = plan.storeCounting || issuingLines.length === 0 || lineErrors.length > 0 || (closeRest && shortBy > 0 && !closeReason.trim());

  const issue = useMutation({
    mutationFn: () => {
      const command = {
        lines: issuingLines.map((line) => ({
          lineId: line.lineId,
          batches: Object.entries(picks[line.lineId] ?? {}).filter(([, q]) => count(q) > 0)
            .map(([batchId, q]) => ({ batchId, quantity: count(q) })),
        })),
        collectedBy: collectedBy.trim() || null,
        closeRest: closeRest && shortBy > 0,
        closeReason: closeRest && shortBy > 0 ? closeReason.trim() : null,
      };
      return issueRequisition(plan.requisitionId, { ...command, idempotencyKey: attempt.keyFor(command) });
    },
    onSuccess: (result) => {
      attempt.settle();
      void invalidateAfterStockMovement(queryClient);
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.requisitions.all });
      queryClient.setQueryData(pharmacyKeys.requisitions.detail(plan.requisitionId), result.requisition);
      showToast(`${result.issueNumber} issued to ${plan.demanderName}. The ward has been emailed.`, "success");
      navigate(`/app/pharmacy/requisitions/${plan.requisitionId}`);
    },
    onError: (e) => {
      attempt.settle(e);
      setError(describeError(e, "The issue couldn't be saved."));
    },
  });

  if (plan.lines.length === 0) {
    return (
      <Card className="p-6 text-[14px]">
        Nothing is waiting to be issued on {plan.number}.{" "}
        <Link className="font-semibold text-text-accent hover:underline" to={`/app/pharmacy/requisitions/${plan.requisitionId}`}>Open it</Link>
      </Card>
    );
  }

  return (
    <div>
      <p className="mb-1.5 text-[13px]">
        <Link to="/app/pharmacy/requisitions" className="text-text-accent hover:underline">Requisitions</Link>
        <span className="text-text-secondary"> / </span>
        <Link to={`/app/pharmacy/requisitions/${plan.requisitionId}`} className="text-text-accent hover:underline">{plan.number}</Link>
        <span className="text-text-secondary"> / Issue</span>
      </p>
      <div className="mb-5 flex flex-wrap items-center gap-2.5">
        <h1 className="text-[22px] font-semibold text-text-primary">Issue <span className="font-mono text-[20px]">{plan.number}</span> to {plan.demanderName}</h1>
        <StatusPill tone={PRIORITY_TONE[plan.priority]}>{PRIORITY_LABEL[plan.priority]}</StatusPill>
      </div>

      {plan.storeCounting && (
        <p role="alert" className="mb-4 rounded-lg border border-warning-500/40 bg-warning-50 px-4 py-3 text-[13.5px] text-warning-600">
          A stock count is open on {plan.storeName}. Post or cancel the count before issuing from it.
        </p>
      )}
      {error && <p role="alert" className="mb-4 rounded-lg border border-danger-500/40 bg-danger-50 px-4 py-3 text-[13.5px] text-danger-600">{error}</p>}

      <Card className="mb-4 grid grid-cols-1 gap-4 p-5 md:grid-cols-3">
        <div><p className="text-[12px] text-text-secondary">Issue from</p><p className="text-[14px] font-semibold text-text-primary">{plan.storeName}</p></div>
        <div><p className="text-[12px] text-text-secondary">Issue note</p><p className="text-[14px] text-text-primary">Numbered when you issue</p></div>
        <Input label="Collected by" value={collectedBy} maxLength={200} placeholder="Who is taking it to the ward" onChange={(e) => setCollectedBy(e.target.value)} />
      </Card>

      <Card className="mb-4 p-5">
        <div className="mb-1 flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-[15px] font-semibold text-text-primary">Lines · batches picked earliest-expiry first</h2>
          <Button variant="ghost" onClick={() => setPicks(proposed(plan))}>Reset to earliest expiry</Button>
        </div>
        <p className="mb-3 text-[12.5px] text-text-secondary">Expired batches aren't offered. Change a batch's quantity to take from another.</p>
        <ul className="divide-y divide-border-subtle">
          {plan.lines.map((line) => {
            const total = issuedOn(line.lineId);
            const owedAfter = Math.max(0, line.outstanding - total);
            return (
              <li key={line.lineId} className="py-4">
                <div className="flex flex-wrap items-start justify-between gap-4">
                  <div className="min-w-0 flex-1">
                    <p className="text-[14px] font-semibold text-text-primary">{line.name}</p>
                    <div className="mt-1 flex flex-wrap gap-1.5">
                      <span className="font-mono text-[12px] text-text-secondary">{line.code}</span>
                      {line.coldChain && <StatusPill tone="neutral" icon={<Snowflake className="size-3" aria-hidden />}>Fridge item, send in a cooler box</StatusPill>}
                      {line.inStore === 0 && <StatusPill tone="danger">None in the store</StatusPill>}
                      {line.inStore > 0 && line.inStore < line.outstanding && <StatusPill tone="warning">{`Short by ${line.outstanding - line.inStore}`}</StatusPill>}
                    </div>
                  </div>
                  <dl className="flex gap-6 text-right">
                    <div><dt className="text-[11px] font-semibold uppercase tracking-wide text-text-secondary">Owed</dt><dd className="text-[16px] font-semibold tabular-nums">{line.outstanding}</dd></div>
                    <div><dt className="text-[11px] font-semibold uppercase tracking-wide text-text-secondary">In store</dt><dd className="text-[16px] font-semibold tabular-nums">{line.inStore}</dd></div>
                    <div><dt className="text-[11px] font-semibold uppercase tracking-wide text-text-secondary">Issuing</dt><dd className="text-[16px] font-semibold tabular-nums">{total}</dd></div>
                    <div><dt className="text-[11px] font-semibold uppercase tracking-wide text-text-secondary">Still owed</dt><dd className={clsx("text-[16px] font-semibold tabular-nums", owedAfter > 0 && "text-warning-600")}>{owedAfter}</dd></div>
                  </dl>
                </div>
                {line.lots.length > 0 && (
                  <ul className="mt-3 flex flex-col gap-1.5">
                    {line.lots.map((lot) => {
                      const value = picks[line.lineId]?.[lot.batchId] ?? "";
                      return (
                        <li key={lot.batchId} className={clsx("flex flex-wrap items-center gap-3 rounded-lg px-3 py-2 text-[13px]", lot.shortDated ? "bg-warning-50" : "bg-surface-sunken")}>
                          <span className="font-mono font-semibold text-text-primary">{lot.lotNumber}</span>
                          <span className="text-text-primary">{lot.expiryDate ? `Expires ${formatDate(lot.expiryDate)}` : "No expiry"}</span>
                          {lot.shortDated && <StatusPill tone="warning">{`Expires in ${pluralise(lot.daysToExpiry ?? 0, "day")}`}</StatusPill>}
                          <span className="ml-auto text-text-secondary tabular-nums">{lot.available} in batch</span>
                          <label className="flex items-center gap-2 text-text-primary">
                            <span className="sr-only">Quantity from batch {lot.lotNumber}</span>
                            <input
                              inputMode="numeric"
                              value={value}
                              onChange={(e) => {
                                const quantity = e.target.value.replace(/\D/g, "");
                                setPicks((current) => ({ ...current, [line.lineId]: { ...current[line.lineId], [lot.batchId]: quantity } }));
                              }}
                              className={clsx("h-9 w-20 rounded-lg border bg-surface-raised px-2.5 text-right tabular-nums focus:outline-none focus:ring-2 focus:ring-brand-200",
                                count(value) > lot.available ? "border-danger-500" : "border-border-strong focus:border-brand-500")}
                            />
                          </label>
                        </li>
                      );
                    })}
                  </ul>
                )}
              </li>
            );
          })}
        </ul>
        {lineErrors.length > 0 && <p role="alert" className="mt-2 text-[13px] text-danger-600">{lineErrors[0]}</p>}
      </Card>

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-5">
        <Card className="p-5 lg:col-span-3">
          {shortBy === 0 ? (
            <p className="text-[14px] text-text-primary">Everything still owed is being issued.</p>
          ) : (
            <fieldset>
              <legend className="mb-1 text-[15px] font-semibold text-text-primary">{shortBy} can't be issued now</legend>
              <p className="mb-3 text-[13px] text-text-secondary">What should happen to it?</p>
              <div className="flex flex-col gap-2.5">
                <label className={clsx("flex cursor-pointer gap-3 rounded-xl border p-3.5", !closeRest ? "border-brand-500 ring-2 ring-brand-200" : "border-border-subtle")}>
                  <input type="radio" name="short" checked={!closeRest} onChange={() => setCloseRest(false)} className="mt-1" />
                  <span><span className="block text-[14px] font-semibold">Keep it owed</span><span className="text-[13px] text-text-secondary">The requisition becomes part-issued and stays in the issue queue.</span></span>
                </label>
                <label className={clsx("flex cursor-pointer gap-3 rounded-xl border p-3.5", closeRest ? "border-brand-500 ring-2 ring-brand-200" : "border-border-subtle")}>
                  <input type="radio" name="short" checked={closeRest} onChange={() => setCloseRest(true)} className="mt-1" />
                  <span><span className="block text-[14px] font-semibold">Close the rest</span><span className="text-[13px] text-text-secondary">The ward is told it won't be issued.</span></span>
                </label>
                {closeRest && <Input label="Reason for closing the rest" required value={closeReason} maxLength={500} onChange={(e) => setCloseReason(e.target.value)} />}
              </div>
            </fieldset>
          )}
        </Card>
        <Card className="flex flex-col gap-2.5 p-5 lg:col-span-2">
          <h2 className="text-[15px] font-semibold text-text-primary">This issue</h2>
          <p className="flex justify-between text-[14px]"><span className="text-text-secondary">Lines</span><span>{issuingLines.length} of {plan.lines.length}</span></p>
          <p className="flex justify-between text-[14px]"><span className="text-text-secondary">Units</span><span>{plan.lines.reduce((s, l) => s + issuedOn(l.lineId), 0)}</span></p>
          <Button className="mt-2" disabled={blocked} loading={issue.isPending} onClick={() => issue.mutate()}>
            Issue {pluralise(issuingLines.length, "line")}
          </Button>
          <p className="text-[12.5px] text-text-secondary">Stock moves from {plan.storeName} to {plan.demanderName}'s own stock, and the ward is emailed the issue note.</p>
        </Card>
      </div>
    </div>
  );
}
