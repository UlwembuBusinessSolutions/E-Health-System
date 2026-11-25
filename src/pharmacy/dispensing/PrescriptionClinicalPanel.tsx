import { useQuery } from "@tanstack/react-query";
import { AlertTriangle, ShieldAlert, Tag } from "lucide-react";
import type { Prescription } from "@/shared/api/pharmacy";
import { getPrescriptionDetails, prescriptionDetailsKey, rands } from "@/shared/api/generatePrescription";
import { printLabels } from "@/clinical/prescribe/MedicineLabel";

// What the pharmacist checks before handing over (Tshwane's dispensing
// header): what it was prescribed for, the patient's allergies, the vitals,
// the prescriber's notes and the reasons given for any warning, and the
// medicine labels to print.
export function PrescriptionClinicalPanel({ prescription: p }: { prescription: Prescription }) {
  const details = useQuery({ queryKey: prescriptionDetailsKey(p.id), queryFn: () => getPrescriptionDetails(p.id), staleTime: 60_000 });
  const d = details.data;
  if (!d) return null;
  const allergies = d.allergiesNow;
  const v = d.vitals;
  const warned = d.items.filter((i) => i.warning || i.note || i.repeats > 0);
  const nameOf = (itemId: string) => p.items.find((i) => i.id === itemId)?.drugName ?? "Medicine";
  return (
    <div className="flex flex-col gap-2 rounded-xl border border-border-subtle bg-surface-sunken/40 p-3 text-[12.5px]">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
        {d.diagnoses.length > 0 && (
          <span>
            <span className="text-text-secondary">Diagnosis: </span>
            {d.diagnoses.map((x) => (
              <span key={x.id} className="mr-1 rounded bg-[#1c2430] px-1.5 py-0.5 text-[11.5px] font-medium text-white">
                {x.name}
              </span>
            ))}
          </span>
        )}
        <span className="inline-flex items-center gap-1">
          <span className="text-text-secondary">Allergies:</span>
          {allergies.status === "KNOWN" ? (
            <span className="inline-flex items-center gap-1 font-semibold text-critical-600">
              <ShieldAlert className="size-3.5" aria-hidden /> {allergies.allergies.map((a) => a.name).join(", ")}
            </span>
          ) : allergies.status === "NONE_KNOWN" ? (
            <span className="font-medium text-success-600">None known</span>
          ) : (
            <span className="font-semibold text-critical-600">Unknown</span>
          )}
        </span>
        {d.totalCost != null && (
          <span>
            <span className="text-text-secondary">Cost: </span>
            {rands(d.totalCost)}
          </span>
        )}
        <button
          type="button"
          onClick={() => printLabels(p.id)}
          className="ml-auto inline-flex items-center gap-1 rounded-md px-2 py-1 font-medium text-brand-600 hover:bg-brand-500/10"
        >
          <Tag className="size-3.5" aria-hidden /> Print labels
        </button>
      </div>
      {v && (
        <div className="flex flex-wrap gap-x-4 gap-y-1">
          {v.bloodPressure && <span><span className="text-text-secondary">BP </span>{v.bloodPressure}</span>}
          {v.glucose != null && <span><span className="text-text-secondary">Glucose </span>{v.glucose}</span>}
          {v.weightKg != null && <span><span className="text-text-secondary">Weight </span>{v.weightKg} kg</span>}
          {v.pulse != null && <span><span className="text-text-secondary">Pulse </span>{v.pulse}</span>}
          {v.temperature != null && <span><span className="text-text-secondary">Temp. </span>{v.temperature} °C</span>}
        </div>
      )}
      {d.notes && (
        <p>
          <span className="text-text-secondary">Prescriber&apos;s note: </span>
          {d.notes}
        </p>
      )}
      {warned.length > 0 && (
        <ul className="flex flex-col gap-1">
          {warned.map((i) => (
            <li key={i.itemId}>
              <span className="font-medium text-text-primary">{nameOf(i.itemId)}: </span>
              {i.repeats > 0 && <span>{i.repeats} repeat{i.repeats === 1 ? "" : "s"}. </span>}
              {i.note && <span>{i.note} </span>}
              {i.warning && (
                <span className={i.warning === "OFF_GUIDELINE" ? "text-warning-600" : "text-critical-600"}>
                  <AlertTriangle className="mr-0.5 inline size-3.5" aria-hidden />
                  {i.warningDetail} Prescriber&apos;s reason: {i.overrideReason}
                </span>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
