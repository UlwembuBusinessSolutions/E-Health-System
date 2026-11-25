import { useState, type FormEvent } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Mail, Pencil, Phone, Plus, Trash2, UsersRound } from "lucide-react";
import {
  addSupplierContact,
  listSupplierContacts,
  removeSupplierContact,
  updateSupplierContact,
  type SupplierContact,
  type SupplierContactPayload,
} from "@/shared/api/pharmacySuppliers";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ConfirmDialog } from "@/pharmacy/components/ConfirmDialog";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { Modal } from "@/pharmacy/components/Modal";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { initials } from "./supplierForm";

// A supplier's contact persons beside its main contact (Tshwane's Contact
// Details): first and last name, email and phone are required.
export function ContactPersons({ supplierId, canEdit }: { supplierId: string; canEdit: boolean }) {
  const { showToast } = useToast();
  const queryClient = useQueryClient();
  const contacts = useQuery({ queryKey: pharmacyKeys.suppliers.contacts(supplierId), queryFn: () => listSupplierContacts(supplierId) });
  const [editing, setEditing] = useState<SupplierContact | "new" | null>(null);
  const [removing, setRemoving] = useState<SupplierContact | null>(null);

  const remove = useMutation({
    mutationFn: (contact: SupplierContact) => removeSupplierContact(supplierId, contact.id),
    onSuccess: (_, contact) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.suppliers.contacts(supplierId) });
      showToast(`${contact.firstName} ${contact.lastName} removed.`, "success");
      setRemoving(null);
    },
    onError: (error) => showToast(describeError(error, "The contact couldn't be removed."), "error"),
  });

  if (contacts.isError) return <ErrorState message={describeError(contacts.error)} onRetry={() => void contacts.refetch()} />;
  if (contacts.isLoading) return <SkeletonRows rows={3} />;
  const list = contacts.data ?? [];

  return (
    <div className="space-y-3">
      {list.length === 0 ? (
        <EmptyState icon={UsersRound} title="No other contact persons" description="The main contact is on the supplier's details." />
      ) : (
        <ul className="divide-y divide-border-subtle rounded-lg border border-border-subtle" aria-label="Contact persons">
          {list.map((contact) => (
            <li key={contact.id} className="flex flex-wrap items-center gap-3 px-4 py-3">
              <span className="grid size-9 shrink-0 place-items-center rounded-full bg-surface-sunken text-[12.5px] font-semibold text-text-accent" aria-hidden>
                {initials(`${contact.firstName} ${contact.lastName}`)}
              </span>
              <div className="min-w-0 flex-1">
                <p className="font-medium text-text-primary">
                  {contact.firstName} {contact.lastName}
                  {contact.position && <span className="ml-2 text-[13px] font-normal text-text-secondary">{contact.position}</span>}
                </p>
                <p className="mt-0.5 flex flex-wrap gap-x-4 gap-y-1 text-[13px] text-text-secondary">
                  <span className="inline-flex items-center gap-1"><Phone className="size-3.5" aria-hidden />{contact.cellPhone ?? contact.phone}</span>
                  <span className="inline-flex items-center gap-1"><Mail className="size-3.5" aria-hidden />{contact.email}</span>
                </p>
              </div>
              {canEdit && (
                <div className="flex gap-1">
                  <Button variant="ghost" icon={<Pencil className="size-4" aria-hidden />} aria-label={`Edit ${contact.firstName} ${contact.lastName}`} onClick={() => setEditing(contact)} />
                  <Button variant="ghost" icon={<Trash2 className="size-4" aria-hidden />} aria-label={`Remove ${contact.firstName} ${contact.lastName}`} onClick={() => setRemoving(contact)} />
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      {canEdit && (
        <Button variant="secondary" icon={<Plus className="size-4" aria-hidden />} onClick={() => setEditing("new")}>
          Add contact person
        </Button>
      )}
      {editing && (
        <ContactDialog
          supplierId={supplierId}
          contact={editing === "new" ? undefined : editing}
          onClose={() => setEditing(null)}
        />
      )}
      <ConfirmDialog
        open={removing !== null}
        title="Remove contact person?"
        body={removing ? `${removing.firstName} ${removing.lastName} will be removed from this supplier.` : ""}
        confirmLabel="Remove"
        tone="danger"
        loading={remove.isPending}
        onConfirm={() => removing && remove.mutate(removing)}
        onCancel={() => setRemoving(null)}
      />
    </div>
  );
}

const EMPTY: SupplierContactPayload = { firstName: "", lastName: "", initials: "", position: "", cellPhone: "", email: "", phone: "", fax: "" };
const digits = (value: string) => value.replace(/[^0-9 ]/g, "");

function ContactDialog({ supplierId, contact, onClose }: { supplierId: string; contact?: SupplierContact; onClose: () => void }) {
  const { showToast } = useToast();
  const queryClient = useQueryClient();
  const [form, setForm] = useState<SupplierContactPayload>(() => (contact ? { ...EMPTY, ...contact } : EMPTY));
  const [errors, setErrors] = useState<Partial<Record<keyof SupplierContactPayload, string>>>({});
  const set = (key: keyof SupplierContactPayload, value: string) => setForm((f) => ({ ...f, [key]: value }));

  const save = useMutation({
    mutationFn: (payload: SupplierContactPayload) =>
      contact ? updateSupplierContact(supplierId, contact.id, payload) : addSupplierContact(supplierId, payload),
    onSuccess: (saved) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.suppliers.contacts(supplierId) });
      showToast(`${saved.firstName} ${saved.lastName} ${contact ? "saved" : "added"}.`, "success");
      onClose();
    },
  });

  function submit(event: FormEvent) {
    event.preventDefault();
    const next: typeof errors = {};
    if (!form.firstName?.trim()) next.firstName = "First name is required.";
    if (!form.lastName?.trim()) next.lastName = "Last name is required.";
    if (!form.phone?.trim()) next.phone = "Phone is required.";
    if (!form.email?.trim()) next.email = "Email is required.";
    else if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(form.email.trim())) next.email = "Enter a valid email address.";
    setErrors(next);
    if (Object.keys(next).length === 0) save.mutate(form);
  }

  return (
    <Modal
      open
      title={contact ? "Edit contact person" : "Add contact person"}
      onClose={onClose}
      dismissible={!save.isPending}
      footer={
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={save.isPending}>Cancel</Button>
          <Button type="submit" form="supplier-contact-form" loading={save.isPending}>Save</Button>
        </div>
      }
    >
      <form id="supplier-contact-form" onSubmit={submit} noValidate className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <Input label="First name" required value={form.firstName} onChange={(e) => set("firstName", e.target.value)} error={errors.firstName} maxLength={100} autoComplete="off" />
        <Input label="Last name" required value={form.lastName} onChange={(e) => set("lastName", e.target.value)} error={errors.lastName} maxLength={100} autoComplete="off" />
        <Input label="Initials" value={form.initials ?? ""} onChange={(e) => set("initials", e.target.value)} maxLength={10} autoComplete="off" />
        <Input label="Position" value={form.position ?? ""} onChange={(e) => set("position", e.target.value)} placeholder="e.g. Sales representative" maxLength={100} autoComplete="off" />
        <Input label="Email" required type="email" value={form.email} onChange={(e) => set("email", e.target.value)} error={errors.email} maxLength={200} autoComplete="off" />
        <Input label="Phone" required value={form.phone} onChange={(e) => set("phone", digits(e.target.value))} inputMode="numeric" error={errors.phone} maxLength={30} autoComplete="off" />
        <Input label="Cell phone" value={form.cellPhone ?? ""} onChange={(e) => set("cellPhone", digits(e.target.value))} inputMode="numeric" maxLength={30} autoComplete="off" />
        <Input label="Fax" value={form.fax ?? ""} onChange={(e) => set("fax", e.target.value)} maxLength={30} autoComplete="off" />
        {save.isError && <p role="alert" className="text-[13px] text-danger-500 sm:col-span-2">{describeError(save.error, "The contact couldn't be saved.")}</p>}
      </form>
    </Modal>
  );
}
