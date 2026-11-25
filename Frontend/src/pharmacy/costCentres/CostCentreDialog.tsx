import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { getFacilities } from "@/shared/api/facilities";
import { addCostCentre, updateCostCentre, type CostCentre } from "@/shared/api/pharmacyCostCentres";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import { Switch } from "@/shared/components/Switch";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { Modal } from "@/pharmacy/components/Modal";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";

interface CostCentreDialogProps {
  /** The account to edit; left out to add one. */
  account?: CostCentre;
  /** Fixes the clinic (the demander form); left out, the clinic is chosen here. */
  facilityId?: string;
  onClose: () => void;
  onSaved: (account: CostCentre) => void;
}

const text = (value: string | null | undefined) => value ?? "";
const orNull = (value: string) => (value.trim() === "" ? null : value.trim());

// Tshwane's "Add Account / Cost Centre": clinic, account name and code / vote
// required; type, annual budget, financial year, sub-programme and
// description optional. Editing can also switch an account off.
export function CostCentreDialog({ account, facilityId, onClose, onSaved }: CostCentreDialogProps) {
  const { showToast } = useToast();
  const queryClient = useQueryClient();
  const clinics = useQuery({ queryKey: ["facilities"], queryFn: getFacilities, staleTime: 5 * 60_000, enabled: !facilityId && !account });
  const [form, setForm] = useState({
    facilityId: account?.facilityId ?? facilityId ?? "",
    name: text(account?.name),
    accountNumber: text(account?.accountNumber),
    accountType: account ? text(account.accountType) : "Primary",
    annualBudget: account?.annualBudget == null ? "" : String(account.annualBudget),
    financialYear: text(account?.financialYear),
    subProgramme: text(account?.subProgramme),
    description: text(account?.description),
    active: account?.active ?? true,
  });
  const [errors, setErrors] = useState<Partial<Record<keyof typeof form, string>>>({});
  const set = <K extends keyof typeof form>(key: K, value: (typeof form)[K]) => {
    setForm((f) => ({ ...f, [key]: value }));
    setErrors((e) => ({ ...e, [key]: undefined }));
  };

  const save = useMutation({
    mutationFn: () => {
      const payload = {
        facilityId: form.facilityId,
        name: form.name.trim(),
        accountNumber: form.accountNumber.trim(),
        accountType: orNull(form.accountType),
        annualBudget: form.annualBudget.trim() === "" ? null : Number(form.annualBudget),
        financialYear: orNull(form.financialYear),
        subProgramme: orNull(form.subProgramme),
        description: orNull(form.description),
        active: form.active,
      };
      return account ? updateCostCentre(account.id, payload) : addCostCentre(payload);
    },
    onSuccess: (saved) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.costCentres.all });
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.demanders.all });
      showToast(`Account ${saved.accountNumber} ${account ? "saved" : "added"}.`, "success");
      onSaved(saved);
    },
  });

  function submit() {
    const next: typeof errors = {};
    if (!form.facilityId) next.facilityId = "Please select a clinic.";
    if (!form.name.trim()) next.name = "Account Name is required.";
    if (!form.accountNumber.trim()) next.accountNumber = "Account Code is required.";
    if (form.annualBudget.trim() && !/^\d+(\.\d{1,2})?$/.test(form.annualBudget.trim())) next.annualBudget = "Rand amount, e.g. 250000.00.";
    setErrors(next);
    if (Object.keys(next).length === 0) save.mutate();
  }

  const year = new Date().getFullYear();
  return (
    <Modal
      open
      title={account ? `Edit account ${account.accountNumber}` : "Add account / cost centre"}
      description={account?.clinicName ?? undefined}
      onClose={onClose}
      dismissible={!save.isPending}
      footer={
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={save.isPending}>Cancel</Button>
          <Button onClick={submit} loading={save.isPending}>{account ? "Save" : "Add account"}</Button>
        </div>
      }
    >
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        {!facilityId && !account && (
          <div className="sm:col-span-2">
            <Select
              label="Clinic"
              required
              value={form.facilityId}
              onChange={(e) => set("facilityId", e.target.value)}
              options={(clinics.data ?? []).map((c) => ({ value: c.id, label: c.name }))}
              placeholder="Select clinic"
              error={errors.facilityId}
            />
          </div>
        )}
        <Input label="Account name" required value={form.name} onChange={(e) => set("name", e.target.value)} maxLength={150} error={errors.name} autoComplete="off" />
        <Input label="Account code / vote" required value={form.accountNumber} onChange={(e) => set("accountNumber", e.target.value)} maxLength={30} error={errors.accountNumber} autoComplete="off" />
        <Input label="Account type" value={form.accountType} onChange={(e) => set("accountType", e.target.value)} maxLength={50} autoComplete="off" />
        <Input
          label="Annual budget"
          value={form.annualBudget}
          onChange={(e) => set("annualBudget", e.target.value.replace(/[^0-9.]/g, ""))}
          inputMode="decimal"
          icon={<span className="text-[14px] font-medium text-text-secondary">R</span>}
          error={errors.annualBudget}
          autoComplete="off"
        />
        <Input label="Financial year" value={form.financialYear} onChange={(e) => set("financialYear", e.target.value)} placeholder={`${year}/${String(year + 1).slice(2)}`} maxLength={20} autoComplete="off" />
        <Input label="Sub-programme / funding source" value={form.subProgramme} onChange={(e) => set("subProgramme", e.target.value)} maxLength={150} autoComplete="off" />
        <div className="sm:col-span-2">
          <Input label="Description" value={form.description} onChange={(e) => set("description", e.target.value)} maxLength={500} autoComplete="off" />
        </div>
        {account && (
          <div className="flex items-center gap-3 sm:col-span-2">
            <Switch checked={form.active} onChange={(on) => set("active", on)} label="Account is active" />
            <span className="text-[13.5px] text-text-primary">{form.active ? "Active" : "Switched off — can't be chosen for a demander"}</span>
          </div>
        )}
        {save.isError && <p role="alert" className="text-[13px] text-danger-500 sm:col-span-2">{describeError(save.error, "The account couldn't be saved.")}</p>}
      </div>
    </Modal>
  );
}
