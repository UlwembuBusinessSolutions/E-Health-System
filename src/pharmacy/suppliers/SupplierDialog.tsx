import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { ApiError } from "@/shared/api/client";
import { createSupplier, DUPLICATE_SUPPLIER_CODE } from "@/shared/api/pharmacySuppliers";
import { Button } from "@/shared/components/Button";
import { Modal } from "@/pharmacy/components/Modal";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { CompanySection, MainContactSection, useAvailability, type SetSupplierField } from "./SupplierFields";
import { blankSupplierForm, toPayload, validateSupplier, type SupplierErrors, type SupplierForm } from "./supplierForm";
import type { SupplierRef } from "./supplierName";

interface SupplierDialogProps {
  /** Pre-fills the name when opened from "Add [typed name] as a new supplier". */
  initialName?: string;
  /** The clinic receiving the stock: the new supplier's clinic unless changed. */
  facilityId?: string;
  onClose: () => void;
  onSaved: (supplier: SupplierRef) => void;
  /** The user chose the supplier that already exists instead of adding a duplicate. */
  onUseExisting: (existing: SupplierRef) => void;
}

// Adding a supplier without leaving the delivery being received: the
// required part of the Add Supplier form (company information and main
// contact). Addresses, banking and notes are filled in later on the
// supplier's page. Rendered only while open, so each opening starts fresh.
export function SupplierDialog({ initialName = "", facilityId = "", onClose, onSaved, onUseExisting }: SupplierDialogProps) {
  const queryClient = useQueryClient();
  const [form, setForm] = useState<SupplierForm>(() => ({ ...blankSupplierForm(facilityId), name: initialName }));
  const [errors, setErrors] = useState<SupplierErrors>({});
  const [duplicate, setDuplicate] = useState<{ existing: SupplierRef; similar: boolean } | null>(null);
  const availability = useAvailability(form);
  const set: SetSupplierField = (key, value) => {
    setForm((f) => ({ ...f, [key]: value }));
    setErrors((e) => ({ ...e, [key]: undefined }));
    if (key === "name") setDuplicate(null);
  };

  const save = useMutation({
    mutationFn: (confirmDistinct: boolean) => createSupplier(toPayload(form, { includeStatus: false, confirmDistinct })),
    onSuccess: (view) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.suppliers.all });
      onSaved({ id: view.id, name: view.details.name });
    },
    onError: (error) => {
      if (error instanceof ApiError && error.code === DUPLICATE_SUPPLIER_CODE && error.existing) {
        setDuplicate({ existing: error.existing, similar: !!error.similar });
      }
    },
  });

  function submit() {
    const found = validateSupplier(form);
    if (availability.codeTaken) found.code = "Supplier code already exists. Please use a unique code.";
    if (availability.emailTaken) found.email = "Supplier email already exists.";
    setErrors(found);
    if (Object.keys(found).length === 0) save.mutate(false);
  }

  const fields = { form, set, errors, availability };
  return (
    <Modal
      open
      size="lg"
      title="Add supplier"
      description="Fields marked * are required. Addresses, banking and contact persons can be added later on the supplier's page."
      onClose={onClose}
      dismissible={!save.isPending}
      footer={
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={save.isPending}>Cancel</Button>
          <Button onClick={submit} loading={save.isPending}>Save supplier</Button>
        </div>
      }
    >
      <div className="space-y-6">
        <CompanySection {...fields} />
        <MainContactSection {...fields} />
        {duplicate && (
          <div role="alert" className="rounded-lg border border-warning-500/40 bg-warning-50 px-4 py-3 text-[13.5px] text-warning-600">
            <p>
              {duplicate.similar ? "The name looks like" : "There is already a supplier called"} <strong>{duplicate.existing.name}</strong>.
            </p>
            <div className="mt-2 flex flex-wrap gap-2">
              <Button onClick={() => onUseExisting(duplicate.existing)}>Use {duplicate.existing.name}</Button>
              {duplicate.similar && <Button variant="secondary" onClick={() => save.mutate(true)}>It's a different supplier</Button>}
            </div>
          </div>
        )}
        {save.isError && !duplicate && (
          <p role="alert" className="text-[13px] text-danger-500">{describeError(save.error, "The supplier couldn't be saved.")}</p>
        )}
      </div>
    </Modal>
  );
}
