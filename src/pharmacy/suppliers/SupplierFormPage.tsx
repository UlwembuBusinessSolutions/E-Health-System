import { useState, type KeyboardEvent } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { StaleNotice } from "@/pharmacy/components/StaleNotice";
import clsx from "clsx";
import { ArrowLeft, RotateCcw, Save } from "lucide-react";
import { ApiError } from "@/shared/api/client";
import { createSupplier, DUPLICATE_SUPPLIER_CODE, getSupplier, updateSupplier, type SupplierView } from "@/shared/api/pharmacySuppliers";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Switch } from "@/shared/components/Switch";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { useUnsavedChangesGuard } from "@/pharmacy/lib/useUnsavedChangesGuard";
import { ContactPersons } from "./ContactPersons";
import { LinkedProducts } from "./LinkedProducts";
import { AddressSection, BankingSection, CompanySection, MainContactSection, NotesSection, useAvailability, type SetSupplierField } from "./SupplierFields";
import { blankSupplierForm, formFromSupplier, tabOfError, toPayload, validateSupplier, type SupplierErrors, type SupplierForm } from "./supplierForm";

type Tab = "address" | "banking" | "notes" | "contacts" | "products";

/** Tshwane's Add New Supplier (/new) and Edit Supplier (/:supplierId/edit). */
export function SupplierFormPage() {
  const { supplierId } = useParams();
  const existing = useQuery({
    queryKey: pharmacyKeys.suppliers.detail(supplierId ?? ""),
    queryFn: () => getSupplier(supplierId!),
    enabled: !!supplierId,
  });
  if (supplierId && existing.isError) return <ErrorState message={describeError(existing.error)} onRetry={() => void existing.refetch()} />;
  if (supplierId && !existing.data) return <SkeletonRows rows={8} />;
  // Keyed so opening another supplier starts from its own saved values.
  return <SupplierFormBody key={supplierId ?? "new"} supplier={existing.data} />;
}

function SupplierFormBody({ supplier }: { supplier?: SupplierView }) {
  const isNew = !supplier;
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const initial = () => (supplier ? formFromSupplier(supplier) : blankSupplierForm(searchParams.get("facilityId") ?? ""));
  const [form, setForm] = useState<SupplierForm>(initial);
  const [saved, setSaved] = useState<SupplierForm>(initial);
  const [errors, setErrors] = useState<SupplierErrors>({});
  const [tab, setTab] = useState<Tab>("address");
  const [similarTo, setSimilarTo] = useState<string | null>(null);
  // The version this form was loaded at: a save made over someone else's change is refused.
  const [version, setVersion] = useState(supplier?.version);
  const [stale, setStale] = useState<string | null>(null);
  const availability = useAvailability(form, supplier?.id);
  const changed = JSON.stringify(form) !== JSON.stringify(saved);

  const set: SetSupplierField = (key, value) => {
    setForm((f) => ({ ...f, [key]: value }));
    setErrors((e) => ({ ...e, [key]: undefined }));
    if (key === "name") setSimilarTo(null);
  };

  useUnsavedChangesGuard(changed, "You have unsaved changes to this supplier. Leave without saving?");

  const save = useMutation({
    mutationFn: (confirmDistinct: boolean) => {
      const payload = toPayload(form, { includeStatus: !isNew, confirmDistinct, version });
      return supplier ? updateSupplier(supplier.id, payload) : createSupplier(payload);
    },
    onSuccess: (view) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.suppliers.all });
      setSimilarTo(null);
      if (isNew) {
        // Tshwane clears the form for the next supplier.
        showToast(`${view.details.name} added.`, "success");
        const next = blankSupplierForm(form.facilityId);
        setForm(next);
        setSaved(next);
        setTab("address");
      } else {
        showToast(`${view.details.name} saved.`, "success");
        setSaved(form);
        navigate(`/app/pharmacy/suppliers/${view.id}`);
      }
    },
    onError: (error) => {
      if (error instanceof ApiError && error.fieldErrors?.conflict === "stale") return setStale(error.message);
      if (error instanceof ApiError && error.code === DUPLICATE_SUPPLIER_CODE) {
        if (error.similar) setSimilarTo(error.existing?.name ?? "another supplier");
        else setErrors((e) => ({ ...e, name: `${error.existing?.name ?? "This supplier"} already exists.` }));
        return;
      }
      showToast(describeError(error, "The supplier couldn't be saved."), "error");
    },
  });

  function submit() {
    const found = validateSupplier(form);
    if (availability.codeTaken) found.code = "Supplier code already exists. Please use a unique code.";
    if (availability.emailTaken) found.email = "Supplier email already exists.";
    setErrors(found);
    const first = Object.keys(found)[0];
    if (first) {
      const onTab = tabOfError(first);
      if (onTab) setTab(onTab);
      showToast(availability.codeTaken || availability.emailTaken ? "Please fix the duplicates before saving." : "Please fill in all required fields.", "error");
      return;
    }
    save.mutate(false);
  }

  // Throws away this form's changes for what is stored now.
  async function reload() {
    if (!supplier) return;
    const latest = await queryClient.fetchQuery({ queryKey: pharmacyKeys.suppliers.detail(supplier.id), queryFn: () => getSupplier(supplier.id) });
    const fresh = formFromSupplier(latest);
    setForm(fresh);
    setSaved(fresh);
    setVersion(latest.version);
    setErrors({});
    setStale(null);
  }

  function leave() {
    if (changed && !window.confirm("You have unsaved changes to this supplier. Leave without saving?")) return;
    navigate(supplier ? `/app/pharmacy/suppliers/${supplier.id}` : "/app/pharmacy/suppliers");
  }

  const tabs: Array<{ id: Tab; label: string }> = [
    { id: "address", label: "Address" },
    { id: "banking", label: "Banking details" },
    { id: "notes", label: "Notes" },
    ...(isNew ? [] : [{ id: "contacts" as Tab, label: "Contact persons" }, { id: "products" as Tab, label: "Linked products" }]),
  ];
  function onTabKey(event: KeyboardEvent<HTMLButtonElement>) {
    if (event.key !== "ArrowRight" && event.key !== "ArrowLeft") return;
    const i = tabs.findIndex((t) => t.id === tab);
    const next = tabs[(i + (event.key === "ArrowRight" ? 1 : tabs.length - 1)) % tabs.length];
    setTab(next.id);
    document.getElementById(`supplier-tab-${next.id}`)?.focus();
  }

  const fields = { form, set, errors };
  return (
    <div>
      <button type="button" onClick={leave} className="mb-3 inline-flex items-center gap-1.5 text-[13.5px] font-medium text-text-secondary hover:text-text-accent">
        <ArrowLeft className="size-4" aria-hidden />
        {supplier ? supplier.details.name : "Suppliers"}
      </button>
      <h1 className="mb-1 text-[22px] font-semibold tracking-tight text-text-primary">{isNew ? "Add new supplier" : "Edit supplier"}</h1>
      <p className="mb-5 text-[13.5px] text-text-secondary">
        {isNew ? "Fields marked * are required. The code is used in purchase order numbers." : `Supplier code ${supplier.details.code ?? "not set yet"}.`}
      </p>

      {stale && <StaleNotice message={stale} onReload={() => void reload()} />}
      <fieldset disabled={save.isPending} className="space-y-4">
        <Card className="space-y-6 p-5">
          <CompanySection {...fields} availability={availability} />
          <MainContactSection {...fields} availability={availability} />
          {!isNew && (
            <section className="border-t border-border-subtle pt-5">
              <h3 className="text-[14px] font-semibold text-text-primary">Supplier status</h3>
              <div className="mt-3 flex items-center gap-3">
                <Switch checked={form.active} onChange={(on) => set("active", on)} label="Supplier is active" disabled={!!supplier.mergedIntoId} />
                <span className="text-[13.5px] text-text-primary">{form.active ? "Active" : "Inactive"}</span>
              </div>
              <p className="mt-1.5 text-[12.5px] text-text-secondary">
                {supplier.mergedIntoId
                  ? `Merged into ${supplier.mergedIntoName}; it stays inactive.`
                  : "Inactive suppliers cannot receive new purchase orders or deliveries, and stop being a clinic's default supplier."}
              </p>
            </section>
          )}
          {similarTo && (
            <div role="alert" className="rounded-lg border border-warning-500/40 bg-warning-50 px-4 py-3 text-[13.5px] text-warning-600">
              <p>The name looks like <strong>{similarTo}</strong>, which is already a supplier. Is this a different company?</p>
              <div className="mt-2 flex gap-2">
                <Button type="button" onClick={() => save.mutate(true)} loading={save.isPending}>Yes, save it as a different supplier</Button>
                <Button variant="secondary" type="button" onClick={() => setSimilarTo(null)}>No, let me change it</Button>
              </div>
            </div>
          )}
        </Card>

        <Card className="p-0">
          <div role="tablist" aria-label="More supplier details" className="flex overflow-x-auto border-b border-border-subtle px-2">
            {tabs.map((t) => (
              <button
                key={t.id}
                id={`supplier-tab-${t.id}`}
                type="button"
                role="tab"
                aria-selected={t.id === tab}
                aria-controls={`supplier-panel-${t.id}`}
                tabIndex={t.id === tab ? 0 : -1}
                onClick={() => setTab(t.id)}
                onKeyDown={onTabKey}
                className={clsx(
                  "relative flex min-h-12 shrink-0 items-center border-b-2 px-4 text-[13.5px] font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-brand-400",
                  t.id === tab ? "border-brand-500 text-text-accent" : "border-transparent text-text-secondary hover:text-text-primary",
                )}
              >
                {t.label}
                {Object.entries(errors).some(([field, message]) => message && tabOfError(field) === t.id) && (
                  <span className="ml-1.5 size-2 rounded-full bg-danger-500" aria-label="has errors" />
                )}
              </button>
            ))}
          </div>
          <div id={`supplier-panel-${tab}`} role="tabpanel" aria-labelledby={`supplier-tab-${tab}`} className="p-5">
            {tab === "address" && <AddressSection {...fields} />}
            {tab === "banking" && <BankingSection {...fields} />}
            {tab === "notes" && <NotesSection {...fields} />}
            {tab === "contacts" && supplier && <ContactPersons supplierId={supplier.id} canEdit />}
            {tab === "products" && supplier && <LinkedProducts supplierId={supplier.id} canLink={supplier.status === "ACTIVE"} />}
          </div>
        </Card>
      </fieldset>

      <div className="sticky bottom-0 z-20 mt-4 rounded-xl border border-border-subtle bg-surface-raised/95 shadow-card backdrop-blur">
        <div className="flex flex-wrap items-center justify-end gap-3 px-4 py-3">
          <span className="mr-auto text-[13px] text-text-secondary" aria-live="polite">
            {save.isPending ? "Saving…" : changed ? "Unsaved changes" : isNew ? "Fill in the form to add a supplier" : "All changes saved"}
          </span>
          {isNew ? (
            <Button type="button" variant="secondary" icon={<RotateCcw className="size-4" aria-hidden />} disabled={!changed || save.isPending} onClick={() => { setForm(saved); setErrors({}); }}>
              Reset
            </Button>
          ) : (
            <Button type="button" variant="secondary" onClick={leave} disabled={save.isPending}>Cancel</Button>
          )}
          <Button type="button" onClick={submit} icon={<Save className="size-4" aria-hidden />} loading={save.isPending} disabled={!isNew && !changed}>
            {isNew ? "Save supplier" : "Save changes"}
          </Button>
        </div>
      </div>
      {isNew && (
        <p className="mt-3 text-[12.5px] text-text-secondary">
          Contact persons and linked products are added after saving, from the supplier's page. <Link to="/app/pharmacy/suppliers" className="font-medium text-text-accent hover:underline">See all suppliers</Link>
        </p>
      )}
    </div>
  );
}
