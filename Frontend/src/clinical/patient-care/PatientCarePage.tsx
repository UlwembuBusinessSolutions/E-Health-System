import { useEffect, useMemo, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import clsx from "clsx";
import { ClipboardList, FileSignature, HeartPulse, Info, Search, Stethoscope } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { canTakeVitals } from "@/auth/roles";
import { ApiError } from "@/shared/api/client";
import { defaultFacilityId, getFacilities } from "@/shared/api/facilities";
import { getVisitCare, visitCareKey } from "@/shared/api/patientCare";
import { getVisit, getVisitByNumber, listVisits, type VisitLookup } from "@/shared/api/visits";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { VISIT_STATUS_OPTIONS } from "@/shared/lib/visitOptions";
import { CareHeader } from "./CareHeader";
import { ConsentTab } from "./ConsentTab";
import { ConsultationTab } from "./ConsultationTab";
import { FirstVisitTab } from "./FirstVisitTab";
import { VitalsTab } from "./VitalsTab";

type Tab = "vitals" | "consent" | "first-visit" | "consultation";
const TABS: Array<{ value: Tab; label: string; icon: typeof HeartPulse }> = [
  { value: "vitals", label: "Vitals", icon: HeartPulse },
  { value: "consent", label: "Consent form", icon: FileSignature },
  { value: "first-visit", label: "First visit", icon: ClipboardList },
  { value: "consultation", label: "Consultation", icon: Stethoscope },
];
const isTab = (v: string | null): v is Tab => TABS.some((t) => t.value === v);

const today = () => new Date().toLocaleDateString("en-CA");

// Clinical Services -> Patient Care (Tshwane's "Add Patient Care"): the
// clinician enters the visit number and sees who the patient is, then sets
// the clinician and classifications and works through the visit's tabs.
// The visit and tab are in the address, so a refresh or a trip to Vitals
// and back lands on the same place.
export function PatientCarePage() {
  const [params, setParams] = useSearchParams();
  const { user } = useAuth();
  const canEdit = canTakeVitals(user?.role);

  const facilitiesQuery = useQuery({ queryKey: ["facilities"], queryFn: getFacilities });
  const clinics = useMemo(
    () => (facilitiesQuery.data ?? []).filter((f) => f.type === "CLINIC" || f.type === "HOSPITAL"),
    [facilitiesQuery.data],
  );
  const [facilityId, setFacilityId] = useState("");
  useEffect(() => {
    const preferred = defaultFacilityId(clinics);
    if (!facilityId && preferred) setFacilityId(preferred);
  }, [facilityId, clinics]);

  const [visitInput, setVisitInput] = useState("");
  const [visit, setVisit] = useState<VisitLookup | null>(null);
  const [lookupError, setLookupError] = useState<string | null>(null);
  const [looking, setLooking] = useState(false);
  const tab: Tab = isTab(params.get("tab")) ? (params.get("tab") as Tab) : "vitals";

  function setParam(name: string, value: string | null) {
    setParams(
      (current) => {
        const next = new URLSearchParams(current);
        if (value) next.set(name, value);
        else next.delete(name);
        return next;
      },
      { replace: true },
    );
  }

  async function findVisit(number: string) {
    const value = number.trim();
    if (!value) return;
    setLooking(true);
    setLookupError(null);
    try {
      const found = await getVisitByNumber(value);
      setVisit(found);
      setVisitInput(found.visitNumber);
      setFacilityId(found.facilityId);
      setParam("visitId", found.visitId);
    } catch (error) {
      setVisit(null);
      setLookupError(error instanceof ApiError ? error.message : "That visit couldn't be found.");
    } finally {
      setLooking(false);
    }
  }

  // Opened with ?visitId= (a refresh, or back from Vitals): load that visit.
  const linkedVisitId = params.get("visitId");
  useEffect(() => {
    if (!linkedVisitId || visit?.visitId === linkedVisitId) return;
    void getVisit(linkedVisitId)
      .then((v) => findVisit(v.visitNumber))
      .catch(() => setLookupError("That visit couldn't be found."));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [linkedVisitId]);

  const todaysVisits = useQuery({
    queryKey: ["visits", "list", facilityId, today(), "care-picker"],
    queryFn: () => listVisits({ facilityId, from: today(), to: today(), page: 0, size: 100 }),
    enabled: !!facilityId,
    refetchInterval: 30_000,
  });
  const suggestions = todaysVisits.data?.items ?? [];
  const visitsToday = todaysVisits.data?.totalItems ?? suggestions.length;

  const care = useQuery({
    queryKey: visitCareKey(visit?.visitId ?? ""),
    queryFn: () => getVisitCare(visit!.visitId),
    enabled: !!visit,
  });

  function startOver() {
    setVisit(null);
    setVisitInput("");
    setLookupError(null);
    setParams(new URLSearchParams(), { replace: true });
  }

  return (
    <div className="mx-auto flex w-full max-w-5xl flex-col gap-5">
      <PageHeader
        title="Patient care"
        description="Enter the visit number to see the patient, choose the clinician and classifications, and record their care."
      />

      {!canEdit && (
        <p role="note" className="flex items-start gap-2.5 rounded-xl border border-border-subtle bg-surface-sunken/60 px-4 py-3 text-[13.5px] text-text-primary">
          <Info className="mt-0.5 size-4 shrink-0 text-text-accent" aria-hidden />
          <span>
            Patient care is recorded by clinical staff: a professional nurse, doctor, clinician or occupational health
            practitioner. You can look a visit up here but not change it.
          </span>
        </p>
      )}

      <Card className="p-5">
        <div className="grid gap-4 md:grid-cols-[minmax(0,1fr)_minmax(0,1.4fr)]">
          <Select
            label="Clinic"
            required
            options={clinics.map((c) => ({ value: c.id, label: c.name }))}
            value={facilityId}
            onChange={(e) => {
              setFacilityId(e.target.value);
              startOver();
            }}
          />
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void findVisit(visitInput);
            }}
          >
            <label htmlFor="care-visit-no" className="mb-1.5 block text-[13px] font-medium text-text-primary">
              Visit No <span className="text-danger-500">*</span>
            </label>
            <div className="flex gap-2">
              <div className="relative flex-1">
                <Search className="pointer-events-none absolute inset-y-0 left-3 my-auto size-4 text-text-secondary" aria-hidden />
                <input
                  id="care-visit-no"
                  list="care-visit-suggestions"
                  value={visitInput}
                  onChange={(e) => {
                    setVisitInput(e.target.value);
                    const exact = suggestions.find((s) => s.visitNumber.toUpperCase() === e.target.value.trim().toUpperCase());
                    if (exact) void findVisit(exact.visitNumber);
                  }}
                  placeholder="e.g. VST261118-03"
                  autoComplete="off"
                  className="h-11 w-full rounded-lg border border-border-strong bg-surface-raised pl-10 pr-3 font-mono text-[15px] uppercase text-text-primary outline-none placeholder:font-sans placeholder:normal-case focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
                />
                <datalist id="care-visit-suggestions">
                  {suggestions.map((s) => (
                    <option key={s.visitId} value={s.visitNumber}>
                      {`${s.firstName} ${s.lastName} · ${VISIT_STATUS_OPTIONS.find((o) => o.value === s.status)?.label ?? s.status}`}
                    </option>
                  ))}
                </datalist>
              </div>
              <Button type="submit" loading={looking} disabled={!visitInput.trim()}>
                Find
              </Button>
            </div>
            <p className="mt-1.5 text-[12.5px] text-text-secondary">
              {suggestions.length > 0
                ? `${visitsToday} visit${visitsToday === 1 ? "" : "s"} at this clinic today — start typing to pick one.`
                : "Type the number from the patient's ticket or visit."}
            </p>
          </form>
        </div>
        {lookupError && (
          <p role="alert" className="mt-3 rounded-lg bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
            {lookupError}
          </p>
        )}
      </Card>

      {visit && care.isError && (
        <p role="alert" className="rounded-lg bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
          This visit's care couldn't be loaded. Refresh the page to try again.
        </p>
      )}

      {visit && care.data && (
        <>
          <CareHeader visit={visit} care={care.data} canEdit={canEdit} />

          <div role="tablist" aria-label="Patient care" className="flex gap-1 overflow-x-auto border-b border-border-subtle [scrollbar-width:none] [&::-webkit-scrollbar]:hidden">
            {TABS.map((t) => (
              <button
                key={t.value}
                type="button"
                role="tab"
                id={`care-tab-${t.value}`}
                aria-selected={tab === t.value}
                aria-controls="care-tab-panel"
                onClick={() => setParam("tab", t.value)}
                className={clsx(
                  "-mb-px inline-flex items-center gap-2 whitespace-nowrap border-b-2 px-4 py-2.5 text-[14px] font-medium transition-colors",
                  "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                  tab === t.value
                    ? "border-brand-500 text-text-primary"
                    : "border-transparent text-text-secondary hover:text-text-primary",
                )}
              >
                <t.icon className="size-4" aria-hidden />
                {t.label}
              </button>
            ))}
          </div>

          <div role="tabpanel" id="care-tab-panel" aria-labelledby={`care-tab-${tab}`}>
            {tab === "vitals" && <VitalsTab visit={visit} canRecord={canEdit} />}
            {tab === "consent" && <ConsentTab visit={visit} canSign={canEdit} />}
            {tab === "first-visit" && <FirstVisitTab patientId={visit.patient.id} visitId={visit.visitId} canEdit={canEdit} />}
            {tab === "consultation" && <ConsultationTab visit={visit} canEdit={canEdit} />}
          </div>
        </>
      )}
    </div>
  );
}
