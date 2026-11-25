import { useState } from "react";
import { ApiError } from "@/shared/api/client";
import { StaleNotice } from "@/pharmacy/components/StaleNotice";
import { useNavigate, useParams, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { ArrowLeft, Check, ChevronLeft, ChevronRight, RotateCcw, Save } from "lucide-react";
import { getFacilities } from "@/shared/api/facilities";
import { createDemander, getDemander, getDemanderOptions, updateDemander, type DemanderView } from "@/shared/api/pharmacyDemanders";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { useUnsavedChangesGuard } from "@/pharmacy/lib/useUnsavedChangesGuard";
import { AuthorisedItems } from "./AuthorisedItems";
import { BasicInfoStep, ContactServiceStep, CostCentreStep, NotesStep, StaffSettingsStep, type SetDemanderField } from "./DemanderSteps";
import { blankDemanderForm, formFromDemander, STEP_OF, STEPS, toPayload, unitTypeLabel, validateDemander, type DemanderErrors, type DemanderForm, type StepId } from "./demanderForm";

/** Tshwane's Add New Demander (/new, 5 steps) and Edit Demander (/:demanderId/edit, + Authorised items). */
export function DemanderFormPage() {
  const { demanderId } = useParams();
  const existing = useQuery({
    queryKey: pharmacyKeys.demanders.detail(demanderId ?? ""),
    queryFn: () => getDemander(demanderId!),
    enabled: !!demanderId,
  });
  if (demanderId && existing.isError) return <ErrorState message={describeError(existing.error)} onRetry={() => void existing.refetch()} />;
  if (demanderId && !existing.data) return <SkeletonRows rows={8} />;
  return <DemanderFormBody key={demanderId ?? "new"} demander={existing.data} />;
}

function DemanderFormBody({ demander }: { demander?: DemanderView }) {
  const isNew = !demander;
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const initial = () => (demander ? formFromDemander(demander) : blankDemanderForm(searchParams.get("facilityId") ?? ""));
  const [form, setForm] = useState<DemanderForm>(initial);
  const [saved, setSaved] = useState<DemanderForm>(initial);
  const [errors, setErrors] = useState<DemanderErrors>({});
  const [step, setStep] = useState<StepId>("basic");
  const [visited, setVisited] = useState<Set<StepId>>(() => new Set(["basic"]));
  // The version this form was loaded at: a save made over someone else's change is refused.
  const [version, setVersion] = useState(demander?.version ?? 0);
  const [stale, setStale] = useState<string | null>(null);
  const changed = JSON.stringify(form) !== JSON.stringify(saved);

  const clinics = useQuery({ queryKey: ["facilities"], queryFn: getFacilities, staleTime: 5 * 60_000 });
  const options = useQuery({
    queryKey: pharmacyKeys.demanders.options(form.facilityId),
    queryFn: () => getDemanderOptions(form.facilityId),
    enabled: !!form.facilityId,
  });

  const set: SetDemanderField = (key, value) => {
    setForm((f) => ({ ...f, [key]: value }));
    setErrors((e) => ({ ...e, [key]: undefined }));
  };

  useUnsavedChangesGuard(changed, "You have unsaved changes to this demander. Leave without saving?");

  const steps: Array<{ id: StepId; label: string }> = isNew ? [...STEPS] : [...STEPS, { id: "items", label: "Authorised items" }];
  const index = steps.findIndex((s) => s.id === step);
  function goTo(next: StepId) {
    setStep(next);
    setVisited((v) => new Set(v).add(next));
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  const save = useMutation({
    mutationFn: () => (demander ? updateDemander(demander.id, toPayload(form), version) : createDemander(toPayload(form))),
    onSuccess: (view) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.demanders.all });
      setSaved(form);
      showToast(isNew ? `${view.details.name} added as ${view.code}.` : `${view.details.name} saved.`, "success");
      // Tshwane goes back to the list after adding; an edit returns to the demander.
      navigate(isNew ? `/app/pharmacy/demanders?clinicId=${view.details.facilityId}` : `/app/pharmacy/demanders/${view.id}`);
    },
    onError: (error) => {
      if (error instanceof ApiError && error.fieldErrors?.conflict === "stale") return setStale(error.message);
      showToast(describeError(error, "The demander couldn't be saved."), "error");
    },
  });

  function submit() {
    const found = validateDemander(form, options.data?.requiresCostCentre ?? true);
    setErrors(found);
    // Open the earliest step with a problem.
    const first = steps.find((s) => Object.keys(found).some((field) => (STEP_OF[field] ?? "basic") === s.id));
    if (first) {
      goTo(first.id);
      showToast("Please fix the highlighted fields.", "error");
      return;
    }
    save.mutate();
  }

  // Throws away this form's changes for what is stored now.
  async function reload() {
    if (!demander) return;
    const latest = await queryClient.fetchQuery({ queryKey: pharmacyKeys.demanders.detail(demander.id), queryFn: () => getDemander(demander.id) });
    const fresh = formFromDemander(latest);
    setForm(fresh);
    setSaved(fresh);
    setVersion(latest.version);
    setErrors({});
    setStale(null);
  }

  function leave() {
    if (changed && !window.confirm("You have unsaved changes to this demander. Leave without saving?")) return;
    navigate(demander ? `/app/pharmacy/demanders/${demander.id}` : "/app/pharmacy/demanders");
  }

  const stepErrors = (id: StepId) => Object.entries(errors).some(([field, message]) => message && (STEP_OF[field] ?? "basic") === id);
  const props = { form, set, errors, options: options.data };
  const clinicName = clinics.data?.find((c) => c.id === form.facilityId)?.name;
  const costCentre = options.data?.costCentres.find((c) => c.id === form.costCentreId);

  return (
    <div>
      <button type="button" onClick={leave} className="mb-3 inline-flex items-center gap-1.5 text-[13.5px] font-medium text-text-secondary hover:text-text-accent">
        <ArrowLeft className="size-4" aria-hidden />
        {demander ? demander.details.name : "Demanders"}
      </button>
      <h1 className="mb-1 text-[22px] font-semibold tracking-tight text-text-primary">{isNew ? "Add new demander" : `Edit demander ${demander.code}`}</h1>
      <p className="mb-5 text-[13.5px] text-text-secondary">A ward, outpatient clinic, consultation room or sub-pharmacy that requisitions stock from one of the clinic's stores.</p>

      {stale && <StaleNotice message={stale} onReload={() => void reload()} />}
      <Card className="p-0">
        <ol className="flex overflow-x-auto border-b border-border-subtle px-2" aria-label="Steps">
          {steps.map((s, i) => {
            const current = s.id === step;
            const done = !current && visited.has(s.id) && i < index;
            return (
              <li key={s.id} className="shrink-0">
                <button
                  type="button"
                  onClick={() => goTo(s.id)}
                  aria-current={current ? "step" : undefined}
                  className={clsx(
                    "flex min-h-12 items-center gap-2 border-b-2 px-4 text-[13.5px] font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-brand-400",
                    current ? "border-brand-500 text-text-accent" : "border-transparent text-text-secondary hover:text-text-primary",
                  )}
                >
                  <span className={clsx("grid size-6 place-items-center rounded-full text-[12px] font-semibold", current ? "bg-brand-500 text-white" : done ? "bg-success-50 text-success-600" : "bg-surface-sunken text-text-secondary")}>
                    {done ? <Check className="size-3.5" aria-hidden /> : i + 1}
                  </span>
                  {s.label}
                  {stepErrors(s.id) && <span className="size-2 rounded-full bg-danger-500" aria-label="has errors" />}
                </button>
              </li>
            );
          })}
        </ol>
        <fieldset disabled={save.isPending} className="p-5">
          <legend className="sr-only">{steps[index].label}</legend>
          {step === "basic" && <BasicInfoStep {...props} code={demander?.code ?? null} clinics={clinics.data ?? []} />}
          {step === "contact" && <ContactServiceStep {...props} />}
          {step === "costCentre" && <CostCentreStep {...props} />}
          {step === "staff" && <StaffSettingsStep {...props} />}
          {step === "notes" && <NotesStep {...props} />}
          {step === "items" && demander && <AuthorisedItems demanderId={demander.id} canEdit={demander.active} />}
        </fieldset>
      </Card>

      <div className="sticky bottom-0 z-20 mt-4 rounded-xl border border-border-subtle bg-surface-raised/95 shadow-card backdrop-blur">
        <div className="flex flex-wrap items-center gap-3 px-4 py-3">
          <p className="mr-auto text-[13px] text-text-secondary" aria-live="polite">
            <span className="font-medium text-text-primary">Step {index + 1} of {steps.length}</span>
            {" · "}Type: {unitTypeLabel(form.unitType)} · Clinic: {clinicName ?? "Not set"} · Cost centre: {costCentre?.accountNumber ?? "Not set"}
            {changed && " · Unsaved changes"}
          </p>
          <Button variant="secondary" icon={<ChevronLeft className="size-4" aria-hidden />} disabled={index === 0} onClick={() => goTo(steps[index - 1].id)}>Prev</Button>
          <Button variant="secondary" disabled={index === steps.length - 1} onClick={() => goTo(steps[index + 1].id)}>
            Next <ChevronRight className="size-4" aria-hidden />
          </Button>
          {isNew ? (
            <Button variant="secondary" icon={<RotateCcw className="size-4" aria-hidden />} disabled={!changed || save.isPending} onClick={() => { setForm(saved); setErrors({}); goTo("basic"); }}>Reset</Button>
          ) : (
            <Button variant="secondary" onClick={leave} disabled={save.isPending}>Cancel</Button>
          )}
          <Button icon={<Save className="size-4" aria-hidden />} loading={save.isPending} disabled={!isNew && !changed} onClick={submit}>
            {isNew ? "Save demander" : "Update demander"}
          </Button>
        </div>
      </div>
    </div>
  );
}
