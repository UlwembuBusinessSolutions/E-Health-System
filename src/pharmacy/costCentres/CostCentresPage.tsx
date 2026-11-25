import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { Landmark, Pencil, Plus } from "lucide-react";
import { getFacilities } from "@/shared/api/facilities";
import { listClinicRequirements, listCostCentres, setClinicRequirement, type CostCentre } from "@/shared/api/pharmacyCostCentres";
import { getCostCentreUsage } from "@/shared/api/pharmacyRequisitions";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { Switch } from "@/shared/components/Switch";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { formatRand } from "@/pharmacy/catalogue/catalogueRules";
import { CostCentreDialog } from "./CostCentreDialog";

/** Tshwane's Settings › Accounts & Cost Centres: clinic requirements and the account list. */
export function CostCentresPage() {
  const [clinicId, setClinicId] = useState("");
  const [dialog, setDialog] = useState<CostCentre | "new" | null>(null);
  const clinics = useQuery({ queryKey: ["facilities"], queryFn: getFacilities, staleTime: 5 * 60_000 });
  const accounts = useQuery({ queryKey: pharmacyKeys.costCentres.list(clinicId), queryFn: () => listCostCentres(clinicId || undefined) });
  // What requisitions have used of each account this financial year (Tshwane's Usage and Remaining).
  const usage = useQuery({ queryKey: pharmacyKeys.costCentres.usage(clinicId), queryFn: () => getCostCentreUsage(clinicId || undefined) });

  return (
    <div>
      <PageHeader
        title="Accounts & cost centres"
        description="Each clinic's budget accounts that demanders' requisitions are charged to, and whether a clinic's demanders must have one."
        action={<Button icon={<Plus className="size-4" aria-hidden />} onClick={() => setDialog("new")}>Add account</Button>}
      />
      <div className="space-y-4">
        <ClinicRequirements />
        <Card className="p-0">
          <div className="flex flex-col gap-3 border-b border-border-subtle p-4 sm:flex-row sm:items-end sm:justify-between">
            <h2 className="text-[15px] font-semibold text-text-primary">Account list</h2>
            <div className="w-full sm:w-64">
              <Select
                label="Clinic"
                value={clinicId}
                onChange={(e) => setClinicId(e.target.value)}
                options={[{ value: "", label: "All clinics" }, ...(clinics.data ?? []).map((c) => ({ value: c.id, label: c.name }))]}
              />
            </div>
          </div>
          {accounts.isError ? (
            <ErrorState message={describeError(accounts.error)} onRetry={() => void accounts.refetch()} />
          ) : accounts.isLoading ? (
            <SkeletonRows rows={4} />
          ) : !accounts.data?.length ? (
            <EmptyState icon={Landmark} title="No accounts yet" description="Add the clinic's cost centre accounts." />
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[60rem] text-[13.5px]" aria-label="Accounts">
                <thead>
                  <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                    <th scope="col" className="px-4 py-3">#</th>
                    <th scope="col" className="px-3 py-3">Clinic</th>
                    <th scope="col" className="px-3 py-3">Account name</th>
                    <th scope="col" className="px-3 py-3">Code / vote</th>
                    <th scope="col" className="px-3 py-3">Type</th>
                    <th scope="col" className="px-3 py-3 text-right">Annual budget</th>
                    <th scope="col" className="px-3 py-3 text-right">Used</th>
                    <th scope="col" className="px-3 py-3 text-right">Remaining</th>
                    <th scope="col" className="px-3 py-3">Financial year</th>
                    <th scope="col" className="px-3 py-3">Sub-programme</th>
                    <th scope="col" className="px-3 py-3">Status</th>
                    <th scope="col" className="px-4 py-3 text-right">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border-subtle">
                  {accounts.data.map((a, i) => (
                    <tr key={a.id}>
                      <td className="px-4 py-2.5 tabular-nums text-text-secondary">{i + 1}</td>
                      <td className="px-3 py-2.5">{a.clinicName}</td>
                      <td className="px-3 py-2.5">
                        <span className="font-medium text-text-primary">{a.name}</span>
                        {a.description && <span className="block text-[12.5px] text-text-secondary">{a.description}</span>}
                      </td>
                      <td className="px-3 py-2.5 font-mono text-[12.5px]">{a.accountNumber}</td>
                      <td className="px-3 py-2.5">{a.accountType ?? "—"}</td>
                      <td className="px-3 py-2.5 text-right tabular-nums">{a.annualBudget === null ? "—" : formatRand(a.annualBudget)}</td>
                      <td className="px-3 py-2.5 text-right tabular-nums">{formatRand(usage.data?.[a.id]?.used ?? 0)}</td>
                      <td className={clsx("px-3 py-2.5 text-right tabular-nums", (usage.data?.[a.id]?.remaining ?? 0) < 0 && "font-semibold text-danger-600")}>
                        {usage.data?.[a.id]?.remaining == null ? "—" : formatRand(usage.data[a.id].remaining)}
                      </td>
                      <td className="px-3 py-2.5">{a.financialYear ?? "—"}</td>
                      <td className="px-3 py-2.5">{a.subProgramme ?? "—"}</td>
                      <td className="px-3 py-2.5">
                        <span className={clsx("rounded-full px-2 py-0.5 text-[12px] font-semibold", a.active ? "bg-success-50 text-success-600" : "bg-ink-100 text-ink-600")}>
                          {a.active ? "Active" : "Switched off"}
                        </span>
                      </td>
                      <td className="px-4 py-2.5 text-right">
                        <Button variant="ghost" icon={<Pencil className="size-4" aria-hidden />} aria-label={`Edit account ${a.accountNumber}`} onClick={() => setDialog(a)} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      </div>
      {dialog && (
        <CostCentreDialog
          account={dialog === "new" ? undefined : dialog}
          facilityId={dialog === "new" && clinicId ? clinicId : undefined}
          onClose={() => setDialog(null)}
          onSaved={() => setDialog(null)}
        />
      )}
    </div>
  );
}

// Tshwane's "Clinic Requirements": whether each clinic's demanders must have a cost centre.
function ClinicRequirements() {
  const { showToast } = useToast();
  const queryClient = useQueryClient();
  const requirements = useQuery({ queryKey: pharmacyKeys.costCentres.requirements, queryFn: listClinicRequirements });
  const change = useMutation({
    mutationFn: ({ facilityId, requires }: { facilityId: string; requires: boolean }) => setClinicRequirement(facilityId, requires),
    onSuccess: (r) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.costCentres.requirements });
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.demanders.all });
      showToast(`${r.clinicName}: cost centre ${r.requiresCostCentre ? "required" : "not required"}.`, "success");
    },
    onError: (error) => showToast(describeError(error, "The setting couldn't be saved."), "error"),
  });

  return (
    <Card className="p-0">
      <div className="border-b border-border-subtle p-4">
        <h2 className="text-[15px] font-semibold text-text-primary">Clinic requirements</h2>
        <p className="mt-0.5 text-[13px] text-text-secondary">When required, a demander can't be saved without a cost centre account.</p>
      </div>
      {requirements.isError ? (
        <ErrorState message={describeError(requirements.error)} onRetry={() => void requirements.refetch()} />
      ) : requirements.isLoading ? (
        <SkeletonRows rows={3} />
      ) : (
        <ul className="divide-y divide-border-subtle" aria-label="Clinic requirements">
          {(requirements.data ?? []).map((r) => (
            <li key={r.facilityId} className="flex items-center justify-between gap-3 px-4 py-3">
              <span className="text-[14px] text-text-primary">{r.clinicName}</span>
              <span className="flex items-center gap-3">
                <span className="text-[13px] text-text-secondary">{r.requiresCostCentre ? "Required" : "Not required"}</span>
                <Switch
                  checked={r.requiresCostCentre}
                  disabled={change.isPending}
                  onChange={(on) => change.mutate({ facilityId: r.facilityId, requires: on })}
                  label={`Cost centre required at ${r.clinicName}`}
                />
              </span>
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}
