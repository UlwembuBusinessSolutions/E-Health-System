import { Activity, Baby, Bandage, Droplets, FlaskConical, Ruler, Scale, TestTube, type LucideIcon } from "lucide-react";
import type { AdditionalObservations } from "@/shared/api/triage";

// The measurements taken with a vitals reading beyond temperature, respiration,
// blood pressure and pulse, as shown on the record (Overview, Vitals tab, the
// full reading and its printout). Vitals are taken on Clinical Services ->
// Vitals.

export const MEASUREMENTS = [
  { key: "weightKg", label: "Weight", unit: "kg", icon: Scale },
  { key: "heightCm", label: "Height / length", unit: "cm", icon: Ruler },
  { key: "glucoseMmolL", label: "Blood glucose", unit: "mmol/L", icon: Droplets },
  { key: "haemoglobinGdl", label: "HB", unit: "g/dL", icon: Droplets },
  { key: "headCircumferenceCm", label: "Head circumference", unit: "cm", icon: Baby },
  { key: "muacCm", label: "MUAC", unit: "cm", icon: Ruler },
  { key: "peakFlowLpm", label: "Peak flow", unit: "L/min", icon: Activity },
] as const;

const GRADES: ReadonlyArray<readonly [string, string]> = [
  ["NEGATIVE", "Negative"], ["TRACE", "Trace"], ["ONE_PLUS", "1+"], ["TWO_PLUS", "2+"], ["THREE_PLUS", "3+"],
  ["FOUR_PLUS", "4+"], ["POSITIVE", "Positive"], ["ABNORMAL", "Abnormal – intervention"],
];
// Ticked on Clinical Services -> Vitals = ABNORMAL; earlier triage readings graded some of them.
export const URINALYSIS_ITEMS = [
  { key: "urineBlood", label: "Blood" },
  { key: "urineUrobilinogen", label: "Urobilinogen" },
  { key: "urineBilirubin", label: "Bilirubin" },
  { key: "urineGlucose", label: "Glucose" },
  { key: "urineLeukocytes", label: "Leukocytes" },
  { key: "urineProtein", label: "Protein" },
  { key: "urineNitrites", label: "Nitrite" },
  { key: "urineKetones", label: "Ketones" },
  { key: "urinePh", label: "pH level" },
] as const;

const OTHER_RESULTS = [
  { key: "pregnancyTest", label: "Pregnancy test", options: [["NEGATIVE", "Negative"], ["POSITIVE", "Positive"], ["INDETERMINATE", "Indeterminate"], ["NOT_TESTED", "Not tested"]] },
  { key: "rhesusFactor", label: "Rhesus factor", options: [["POSITIVE", "Positive"], ["NEGATIVE", "Negative"], ["NOT_DONE", "Not tested"]] },
] as const;

function Tile({ icon: Icon, label, value, unit, caption, captionAlert }: { icon: LucideIcon; label: string; value: string; unit?: string; caption?: string; captionAlert?: boolean }) {
  return <div className="rounded-xl border border-border-subtle bg-surface-sunken/40 p-3">
    <p className="flex items-center gap-1.5 text-xs text-text-secondary"><Icon className="size-3.5 text-text-accent" aria-hidden />{label}</p>
    <p className="mt-1 text-base font-semibold tabular-nums text-text-primary">{value} <span className="text-xs font-normal text-text-secondary">{unit}</span></p>
    {caption && <p className={`mt-1 text-xs font-medium ${captionAlert ? "text-critical-600" : "text-success-600"}`}>{caption}</p>}
  </div>;
}

export function AdditionalVitalsSummary({ value }: { value?: AdditionalObservations | null }) {
  if (!value || !Object.entries(value).some(([key, v]) => v != null && !(key === "headCircumferenceClinicallyIndicated" && v === false))) return null;
  const urine = URINALYSIS_ITEMS.filter(({ key }) => value[key] != null);
  return <section className="space-y-3"><h3 className="flex items-center gap-2 text-sm font-semibold text-text-primary"><FlaskConical className="size-4 text-text-accent" aria-hidden />Measurements &amp; investigations</h3>
    <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-4">
      {value.traumaPresent != null && <Tile icon={Bandage} label="Recent trauma" value={value.traumaPresent ? "Present" : "None"} />}
      {MEASUREMENTS.map(({ key, label, unit, icon }) => {
        if (value[key] == null) return null;
        const headFinding = key === "headCircumferenceCm" ? value.headCircumferenceFinding : null;
        const findingLabel = headFinding === "NORMAL_SIZE" ? "Finding: Normal size"
          : headFinding === "ABNORMAL_SIZE" ? "Finding: Abnormal size" : undefined;
        return <Tile key={key} icon={icon} label={label} value={String(value[key])} unit={unit}
          caption={findingLabel} captionAlert={headFinding === "ABNORMAL_SIZE"} />;
      })}
      {value.bmi != null && <Tile icon={Scale} label="BMI" value={String(value.bmi)} unit="kg/m²" />}
      {OTHER_RESULTS.map(({ key, label, options }) => value[key] != null && <Tile key={key} icon={TestTube} label={label} value={options.find(([id]) => id === value[key])?.[1] ?? String(value[key])} />)}
      {value.pregnancyWeeks != null && <Tile icon={Baby} label="Weeks of pregnancy" value={String(value.pregnancyWeeks)} unit="weeks" />}
    </div>
    {(urine.length > 0 || value.urinalysisNote) && <div className="rounded-xl border border-border-subtle bg-surface-sunken/40 p-3">
      <p className="flex items-center gap-1.5 text-xs text-text-secondary"><TestTube className="size-3.5 text-text-accent" aria-hidden />Urinalysis</p>
      {urine.length > 0 && <ul className="mt-1.5 flex flex-wrap gap-1.5">
        {urine.map(({ key, label }) => <li key={key} className="rounded-full bg-surface-raised px-2.5 py-1 text-[12.5px] font-medium text-text-primary">
          {label}: {GRADES.find(([id]) => id === value[key])?.[1] ?? value[key]}
        </li>)}
      </ul>}
      {value.urinalysisNote && <p className="mt-1.5 text-[13px] text-text-primary">{value.urinalysisNote}</p>}
    </div>}
  </section>;
}
