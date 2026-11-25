import { useMemo, useState, type KeyboardEvent } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { ArrowLeft, CheckCircle2, CircleAlert, Save } from "lucide-react";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { formatDateTime } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { useUnsavedChangesGuard } from "@/pharmacy/lib/useUnsavedChangesGuard";
import { useDebouncedValue } from "@/pharmacy/lib/useDebouncedValue";
import { useFacilitySelection } from "@/pharmacy/lib/useFacilitySelection";
import {
  checkIcnTaken,
  createCatalogueProduct,
  getCatalogueProduct,
  updateCatalogueProduct,
  type CatalogueListCode,
  type CatalogueLookup,
  type CatalogueProduct,
} from "@/shared/api/pharmacyCatalogue";
import {
  EDITOR_TABS,
  autoCode,
  blankForm,
  formFromProduct,
  missingForDispensing,
  suggestDescription,
  tabOfField,
  toPayload,
  validate,
  type FormErrors,
  type ProductForm,
  type SetField,
} from "./catalogueRules";
import { ChangeLog } from "./ChangeLog";
import { ClassificationTab, CodeTab, DispensingTab, PackTab, StockTab } from "./EditorTabs";
import type { LookupFieldKey, TabProps } from "./editorFields";
import { LookupManagerDialog } from "./LookupManagerDialog";
import { useCatalogueLookups } from "./useCatalogueLookups";

type TabId = (typeof EDITOR_TABS)[number]["id"] | "log";

// The clinic's part of the form: switching clinic swaps only these.
const CLINIC_FIELDS = [
  "stocked", "binLocationId", "minimum", "maximum", "safetyStock", "leadTimeDays", "reviewPeriodDays", "reorderPoint",
  "safetyFactor", "orderCycleDays", "autoReturn", "avgMonthlyConsumption", "stdDeviation", "serviceLevelZ",
] as const satisfies ReadonlyArray<keyof ProductForm>;

function withClinicPart(form: ProductForm, from: ProductForm): ProductForm {
  const next = { ...form };
  for (const field of CLINIC_FIELDS) (next as Record<string, unknown>)[field] = from[field];
  return next;
}

const clinicPartChanged = (a: ProductForm, b: ProductForm) => CLINIC_FIELDS.some((field) => a[field] !== b[field]);

// Pharmacy -> Product Catalogue -> Add product / a product. One page for
// adding, viewing and editing, in Tshwane's groups: Code & Description,
// Pack & Pricing, Dispensing, Classification, Status & Stock (plus the
// change log of a saved product).
export function ProductEditorPage() {
  const { productId } = useParams();
  const isNew = !productId;
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const { facilities, facilityId, selectFacility } = useFacilitySelection();
  const lookups = useCatalogueLookups();

  const product = useQuery({
    queryKey: pharmacyKeys.catalogue.detail(productId ?? "new", facilityId),
    queryFn: () => getCatalogueProduct(productId!, facilityId),
    enabled: !isNew && !!facilityId,
  });

  const [form, setForm] = useState<ProductForm>(blankForm);
  const [baseline, setBaseline] = useState<ProductForm>(blankForm);
  // The product as last loaded (or saved) and the clinic its stock part is for.
  const [loaded, setLoaded] = useState<{ product: CatalogueProduct; facilityId: string } | null>(null);
  const synced = loaded?.product ?? null;
  const [errors, setErrors] = useState<FormErrors>({});
  const [tab, setTab] = useState<TabId>("code");
  const [managing, setManaging] = useState<{ list: CatalogueListCode; field?: keyof ProductForm } | null>(null);

  // A product read from the server becomes the form, once it has settled.
  // Reading it for another clinic only swaps the clinic's part, keeping the
  // other unsaved edits. A background refresh of the same product and clinic
  // (after a list is edited, say) changes nothing, so nothing typed is lost,
  // and the version the editor opened stays the one a save is checked against.
  if (product.data && !product.isFetching && (loaded?.product.id !== product.data.id || loaded.facilityId !== facilityId)) {
    const fresh = formFromProduct(product.data);
    const sameProduct = loaded?.product.id === product.data.id;
    setLoaded({ product: sameProduct ? loaded!.product : product.data, facilityId });
    setForm((current) => (sameProduct ? withClinicPart(current, fresh) : fresh));
    setBaseline((current) => (sameProduct ? withClinicPart(current, fresh) : fresh));
  }

  const set: SetField = (key, value) => {
    setForm((current) => ({ ...current, [key]: value }));
    if (errors[key]) setErrors(({ [key]: _, ...rest }) => rest);
  };

  const label = (list: CatalogueListCode, id: string) => lookups.label(list, id);
  const suggestion = suggestDescription({
    generic: label("GENERIC_NAME", form.genericNameId),
    strength: label("STRENGTH", form.strengthId),
    form: label("DOSAGE_FORM", form.dosageFormId),
    packSize: form.packSize,
    packType: label("PACK_TYPE", form.packTypeId),
    route: label("ROUTE", form.routeId),
    excludeGeneric: form.excludeGenericInDescription,
  });
  const description = form.descriptionAuto ? suggestion : form.description;
  const effective = useMemo(() => ({ ...form, description }), [form, description]);
  const code = autoCode(label("GENERIC_NAME", form.genericNameId), label("STRENGTH", form.strengthId), label("DOSAGE_FORM", form.dosageFormId), form.packSize);
  const missing = missingForDispensing(form);
  const changed = JSON.stringify(form) !== JSON.stringify(baseline);
  // The clinic's part is shown only once that clinic's figures have arrived,
  // so one clinic's settings can never be saved against another.
  const clinicReady = isNew || loaded?.facilityId === facilityId;

  // The ICN is checked while it is typed, so a duplicate shows before Save.
  const icn = useDebouncedValue(form.icn.trim(), 400);
  const icnCheck = useQuery({
    queryKey: [...pharmacyKeys.catalogue.all, "icn", icn],
    queryFn: () => checkIcnTaken(icn),
    enabled: isNew && icn.length > 0,
    staleTime: 10_000,
  });
  const icnTaken = isNew && icn === form.icn.trim() && icnCheck.data?.taken === true;

  useUnsavedChangesGuard(changed, "You have unsaved changes to this product. Leave without saving?");

  const save = useMutation({
    mutationFn: ({ forFacility }: { forFacility: string }) => {
      const payload = toPayload(effective, forFacility, isNew ? undefined : synced?.version);
      return isNew ? createCatalogueProduct(payload) : updateCatalogueProduct(productId!, payload);
    },
    onSuccess: (saved, { forFacility }) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.catalogue.all });
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.stock.all });
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.products.all });
      queryClient.setQueryData(pharmacyKeys.catalogue.detail(saved.id, forFacility), saved);
      const fresh = formFromProduct(saved);
      setLoaded({ product: saved, facilityId: forFacility });
      setForm(fresh);
      setBaseline(fresh);
      showToast(isNew ? `${saved.description} added to the catalogue.` : `Changes to ${saved.description} saved.`, "success");
      if (saved.stockProfile?.stocked && !saved.dispensingReady) {
        showToast(`Stocked here, but not ready to dispense yet. Still needed: ${saved.dispensingMissing.join(", ")}.`, "info");
      }
      if (isNew) navigate(`/app/pharmacy/catalogue/${saved.id}?facilityId=${forFacility}`, { replace: true });
    },
    onError: (error) => showToast(describeError(error, "The product couldn't be saved. Please try again."), "error"),
  });

  function submit() {
    const found = validate(effective, { isNew, switchingOn: isNew ? form.stocked : form.stocked && !baseline.stocked });
    if (icnTaken) found.icn = "Another product already has this ICN.";
    setErrors(found);
    const first = Object.keys(found)[0] as keyof ProductForm | undefined;
    if (first) {
      setTab(tabOfField(first));
      showToast("Check the highlighted fields.", "error");
      return;
    }
    save.mutate({ forFacility: facilityId });
  }

  function changeClinic(id: string) {
    if (id === facilityId) return;
    // A product being added has no clinic figures yet; they go with it to the clinic chosen.
    if (!isNew && clinicPartChanged(form, baseline) && !window.confirm("The stock settings for this clinic are not saved. Switch clinic and lose them?")) return;
    selectFacility(id);
  }

  function onAdded(list: CatalogueListCode, item: CatalogueLookup) {
    const field = managing?.list === list ? managing.field : undefined;
    if (!field) return;
    setForm((current) => {
      const value = current[field];
      return { ...current, [field]: Array.isArray(value) ? [...value, item.id] : item.id };
    });
  }

  // Choosing a form that the Forms list marks as injectable ticks Injectable.
  function chooseLookup(list: CatalogueListCode, field: LookupFieldKey, id: string) {
    set(field, id);
    if (list === "DOSAGE_FORM" && lookups.items("DOSAGE_FORM").find((i) => i.id === id)?.attributes.injectable === "Yes") {
      set("injectable", true);
    }
  }

  const tabProps: TabProps = {
    form,
    set,
    errors,
    lookups,
    manage: (list, field) => setManaging({ list, field }),
    lookup: (list, field: LookupFieldKey, fieldLabel) => ({
      list,
      label: fieldLabel,
      value: form[field],
      onChange: (id: string) => chooseLookup(list, field, id),
      lookups,
      onManage: () => setManaging({ list, field }),
      error: errors[field],
    }),
  };

  const tabErrors = new Set<TabId>(Object.keys(errors).map((f) => tabOfField(f as keyof ProductForm)));
  if (icnTaken) tabErrors.add("code");
  const facilityName = facilities.find((f) => f.id === facilityId)?.name ?? "this clinic";
  const tabs: Array<{ id: TabId; label: string }> = isNew ? [...EDITOR_TABS] : [...EDITOR_TABS, { id: "log", label: "Change log" }];

  function onTabKey(event: KeyboardEvent<HTMLButtonElement>) {
    if (event.key !== "ArrowRight" && event.key !== "ArrowLeft") return;
    const index = tabs.findIndex((t) => t.id === tab);
    const next = tabs[(index + (event.key === "ArrowRight" ? 1 : tabs.length - 1)) % tabs.length];
    setTab(next.id);
    document.getElementById(`product-tab-${next.id}`)?.focus();
  }

  if (!isNew && product.isError && !synced) {
    return <ErrorState message={describeError(product.error, "This product couldn't be loaded.")} onRetry={() => void product.refetch()} />;
  }
  if (lookups.query.isError) {
    return <ErrorState message={describeError(lookups.query.error, "The catalogue lists couldn't be loaded.")} onRetry={() => void lookups.query.refetch()} />;
  }
  const loading = (!isNew && !synced) || lookups.query.isLoading;
  const saveLabel = save.isPending
    ? "Saving…"
    : !isNew && !clinicReady
      ? `Loading ${facilityName}…`
      : changed && !isNew
        ? "Unsaved changes"
        : isNew
          ? form.stocked ? `Will be stocked at ${facilityName}` : `Will not be stocked at ${facilityName} yet`
          : "All changes saved";

  return (
    <div>
      <Link to={`/app/pharmacy/catalogue?facilityId=${facilityId}`} className="mb-3 inline-flex items-center gap-1.5 text-[13.5px] font-medium text-text-secondary hover:text-brand-700">
        <ArrowLeft className="size-4" aria-hidden />
        Product Catalogue
      </Link>

      <div className="mb-5 min-w-0">
        <h1 className="text-[22px] font-semibold tracking-tight text-text-primary">
          {isNew ? "Add product" : (synced?.description ?? "Product")}
        </h1>
        <div className="mt-1.5 flex flex-wrap items-center gap-x-4 gap-y-1.5 text-[13px] text-text-secondary">
          {!isNew && <span>ICN <span className="font-mono text-text-primary">{form.icn}</span></span>}
          {code && <span>Code <span className="font-mono text-text-primary">{code}</span></span>}
          <span className={clsx("inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[12px] font-semibold", missing.length ? "bg-amber-50 text-amber-600" : "bg-success-50 text-success-600")}>
            {missing.length ? <CircleAlert className="size-3.5" aria-hidden /> : <CheckCircle2 className="size-3.5" aria-hidden />}
            {missing.length ? "Incomplete" : "Dispensing ready"}
          </span>
          {!form.active && <span className="rounded-full bg-ink-100 px-2 py-0.5 text-[12px] font-semibold text-ink-600">Inactive</span>}
        </div>
        {synced && (
          <p className="mt-1.5 text-[12.5px] text-text-secondary">
            Added by {synced.createdByName} on {formatDateTime(synced.createdAt)}
            {synced.updatedByName && synced.updatedAt && `. Last changed by ${synced.updatedByName} on ${formatDateTime(synced.updatedAt)}`}.
          </p>
        )}
      </div>

      <Card className="p-0">
        <div role="tablist" aria-label="Product details" className="flex overflow-x-auto border-b border-border-subtle px-2">
          {tabs.map((t) => {
            const selected = t.id === tab;
            return (
              <button
                key={t.id}
                id={`product-tab-${t.id}`}
                type="button"
                role="tab"
                aria-selected={selected}
                aria-controls={`product-panel-${t.id}`}
                tabIndex={selected ? 0 : -1}
                onClick={() => setTab(t.id)}
                onKeyDown={onTabKey}
                className={clsx(
                  "relative flex min-h-12 shrink-0 items-center gap-2 border-b-2 px-4 text-[13.5px] font-medium transition-colors",
                  "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-brand-400",
                  selected ? "border-brand-500 text-text-accent" : "border-transparent text-text-secondary hover:text-text-primary",
                )}
              >
                {t.label}
                {tabErrors.has(t.id) && <span className="size-2 rounded-full bg-danger-500" aria-label="has problems" />}
              </button>
            );
          })}
        </div>
        <div id={`product-panel-${tab}`} role="tabpanel" aria-labelledby={`product-tab-${tab}`} className="p-5 sm:p-6">
          {loading ? (
            <SkeletonRows rows={6} />
          ) : tab === "log" ? (
            <ChangeLog productId={productId!} />
          ) : (
            // Locked while saving, so nothing typed meanwhile is lost when the saved product comes back.
            <fieldset disabled={save.isPending} className="m-0 min-w-0 border-0 p-0">
              {tab === "code" ? (
                <CodeTab
                  {...tabProps}
                  isNew={isNew}
                  description={description}
                  suggestion={suggestion}
                  onDescription={(text) => setForm((f) => ({ ...f, description: text, descriptionAuto: false }))}
                  onUseSuggestion={() => setForm((f) => ({ ...f, descriptionAuto: true }))}
                  icnTaken={icnTaken}
                  autoCode={code}
                  missing={missing}
                />
              ) : tab === "pack" ? (
                <PackTab {...tabProps} isNew={isNew} />
              ) : tab === "dispensing" ? (
                <DispensingTab {...tabProps} />
              ) : tab === "classification" ? (
                <ClassificationTab {...tabProps} />
              ) : clinicReady ? (
                <StockTab
                  {...tabProps}
                  facilities={facilities}
                  facilityId={facilityId}
                  onFacility={changeClinic}
                  facilityName={facilityName}
                  onHand={isNew ? 0 : (product.data?.onHand ?? synced?.onHand ?? 0)}
                  isNew={isNew}
                />
              ) : (
                <SkeletonRows rows={6} />
              )}
            </fieldset>
          )}
        </div>
      </Card>

      {/* Stays in view at the bottom of the content column while the tabs scroll. */}
      <div data-save-bar className="sticky bottom-0 z-20 mt-4 rounded-xl border border-border-subtle bg-surface-raised/95 shadow-card backdrop-blur">
        <div className="flex flex-wrap items-center justify-end gap-3 px-4 py-3">
          <span className="mr-auto text-[13px] text-text-secondary" aria-live="polite">{saveLabel}</span>
          <Button
            variant="secondary"
            disabled={save.isPending}
            onClick={() => {
              if (changed && !window.confirm("You have unsaved changes to this product. Leave without saving?")) return;
              navigate(`/app/pharmacy/catalogue?facilityId=${facilityId}`);
            }}
          >
            {isNew ? "Cancel" : "Back to list"}
          </Button>
          <Button
            icon={<Save className="size-4" aria-hidden />}
            loading={save.isPending}
            disabled={loading || !clinicReady || (!isNew && !changed) || !facilityId}
            onClick={submit}
          >
            {isNew ? "Add product" : "Save changes"}
          </Button>
        </div>
      </div>

      <LookupManagerDialog list={managing?.list ?? null} lookups={lookups} onClose={() => setManaging(null)} onAdded={onAdded} />
    </div>
  );
}
