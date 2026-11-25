// What a vital sign means for this patient, shown beside the value as it is
// typed (Clinical Services -> Vitals) and on the vitals record. Based on the
// City of Tshwane's vitals checks, with their bugs corrected:
//   - respiration uses the IMCI fast-breathing cut-offs for under-5s (Tshwane's
//     bands overlap, so fast breathing was never shown);
//   - the child weight check uses age in months (Tshwane compared years against
//     month bands, so every child got the under-2 band);
//   - MUAC uses the standard 6-59 month cut-offs (Tshwane ran only at age 1 and
//     labelled every result "Normal");
//   - peak flow has no label (Tshwane's 0-15 bands don't fit litres per minute).
// These are aids for the nurse, not a diagnosis.

export type Tone = "good" | "warn" | "bad";
export interface Finding {
  tone: Tone;
  text: string;
}

export interface PatientAge {
  years: number;
  months: number; // whole months since birth
  weeks: number;
  days: number; // days past the whole months (for the "4 months, 12 days" display)
}

export function ageOn(dateOfBirth: string, today = new Date()): PatientAge {
  const born = new Date(`${dateOfBirth}T00:00:00`);
  let years = today.getFullYear() - born.getFullYear();
  let months = today.getMonth() - born.getMonth();
  let days = today.getDate() - born.getDate();
  if (days < 0) {
    months -= 1;
    days += new Date(today.getFullYear(), today.getMonth(), 0).getDate();
  }
  if (months < 0) {
    years -= 1;
    months += 12;
  }
  const weeks = Math.floor((today.getTime() - born.getTime()) / (7 * 24 * 3600 * 1000));
  return { years, months: years * 12 + months, weeks, days };
}

// "4 months, 12 days" under 5 (as Tshwane shows it), otherwise "37 years".
export function ageText(age: PatientAge): string {
  if (age.years < 5) {
    const parts = [];
    if (age.months > 0) parts.push(`${age.months} month${age.months === 1 ? "" : "s"}`);
    parts.push(`${age.days} day${age.days === 1 ? "" : "s"}`);
    return parts.join(", ");
  }
  return `${age.years} years`;
}

// Which measurements the form asks for at this age and sex (Tshwane's rules):
// head circumference and MUAC up to 15; blood pressure, BMI and peak flow from
// 15; pregnancy test, weeks, HB and rhesus for females from 13.
export function fieldsFor(age: PatientAge, sex: string | null | undefined) {
  return {
    childGrowth: age.years <= 15,
    adultMeasures: age.years >= 15,
    pregnancy: sex === "FEMALE" && age.years >= 13,
  };
}

export function temperatureFinding(celsius: number, age: PatientAge): Finding | null {
  if (!Number.isFinite(celsius)) return null;
  if (celsius < 35.5) return { tone: "bad", text: "Hypothermia – seek medical attention" };
  if (age.years <= 5) {
    if (celsius > 37.5) return { tone: "bad", text: "Fever" };
    return { tone: "good", text: "Normal" };
  }
  if (celsius > 37.7) return { tone: "bad", text: "Fever" };
  if (celsius >= 36.1) return { tone: "good", text: "Normal" };
  return { tone: "warn", text: "Below normal" };
}

export function respirationFinding(rate: number, age: PatientAge): Finding | null {
  if (!Number.isFinite(rate) || rate <= 0) return null;
  const m = age.months;
  // IMCI fast breathing.
  if (m < 2) return rate >= 60 ? { tone: "bad", text: "Fast breathing" } : rate < 30 ? { tone: "warn", text: "Slow breathing" } : { tone: "good", text: "Normal" };
  if (m < 12) return rate >= 50 ? { tone: "bad", text: "Fast breathing" } : rate < 20 ? { tone: "warn", text: "Slow breathing" } : { tone: "good", text: "Normal" };
  if (m < 60) return rate >= 40 ? { tone: "bad", text: "Fast breathing" } : rate < 20 ? { tone: "warn", text: "Slow breathing" } : { tone: "good", text: "Normal" };
  if (m < 120) return rate > 27 ? { tone: "bad", text: "Fast breathing" } : rate < 15 ? { tone: "warn", text: "Slow breathing" } : { tone: "good", text: "Normal" };
  return rate > 20 ? { tone: "bad", text: "Fast breathing" } : rate < 12 ? { tone: "warn", text: "Slow breathing" } : { tone: "good", text: "Normal" };
}

// Normal pulse by age in months (Tshwane's bands, without their overlaps).
const PULSE_BANDS: Array<[number, number, number]> = [
  [3, 70, 180], // under 3 months
  [36, 80, 130],
  [72, 80, 120],
  [132, 70, 110],
  [180, 60, 105],
  [Infinity, 50, 119],
];
export function pulseFinding(bpm: number, age: PatientAge): Finding | null {
  if (!Number.isFinite(bpm) || bpm <= 0) return null;
  const [, low, high] = PULSE_BANDS.find(([upTo]) => age.months < upTo) ?? PULSE_BANDS[PULSE_BANDS.length - 1];
  return bpm >= low && bpm <= high
    ? { tone: "good", text: "Normal" }
    : { tone: "bad", text: `Intervention required (normal ${low}–${high})` };
}

// "120/80" -> {systolic, diastolic}; null when it isn't a complete reading.
export function parseBloodPressure(text: string): { systolic: number; diastolic: number } | null {
  const match = /^\s*(\d{2,3})\s*\/\s*(\d{2,3})\s*$/.exec(text);
  return match ? { systolic: Number(match[1]), diastolic: Number(match[2]) } : null;
}

// Adults (18+) only, as in Tshwane.
export function bloodPressureFinding(systolic: number, diastolic: number, age: PatientAge): Finding | null {
  if (age.years < 18) return null;
  if (systolic >= 180 || diastolic >= 110) return { tone: "bad", text: "Hypertensive crisis – seek emergency care" };
  if (systolic >= 160 || diastolic >= 100) return { tone: "bad", text: "Stage 2 hypertension" };
  if (systolic >= 140 || diastolic >= 90) return { tone: "bad", text: "Stage 1 hypertension" };
  if (systolic >= 130 || diastolic >= 85) return { tone: "warn", text: "Elevated – lifestyle changes" };
  return { tone: "good", text: "Normal" };
}

export function glucoseFinding(mmol: number): Finding | null {
  if (!Number.isFinite(mmol) || mmol <= 0) return null;
  if (mmol < 4) return { tone: "bad", text: "Hypoglycaemia – intervention required" };
  if (mmol < 5.6) return { tone: "good", text: "Normal" };
  if (mmol < 7) return { tone: "warn", text: "Prediabetes (fasting)" };
  if (mmol < 11.1) return { tone: "bad", text: "Possible diabetes (fasting)" };
  return { tone: "bad", text: "Hyperglycaemia – intervention required" };
}

export function bmiOf(weightKg: number, heightCm: number): number | null {
  if (!(weightKg > 0) || !(heightCm > 0)) return null;
  return Math.round((weightKg / (heightCm / 100) ** 2) * 10) / 10;
}

export function bmiFinding(bmi: number, age: PatientAge): Finding | null {
  if (!Number.isFinite(bmi)) return null;
  if (age.years <= 12) {
    if (bmi < 14) return { tone: "bad", text: "Underweight (child) – monitor growth" };
    if (bmi <= 17) return { tone: "good", text: "Normal (child)" };
    if (bmi <= 19) return { tone: "warn", text: "Overweight (child) – dietary review" };
    return { tone: "bad", text: "Obese (child) – refer" };
  }
  if (bmi < 16) return { tone: "bad", text: "Severely underweight – refer to dietician" };
  if (bmi < 17) return { tone: "bad", text: "Moderately underweight – refer to dietician" };
  if (bmi < 18.5) return { tone: "warn", text: "Mildly underweight – refer to dietician" };
  if (bmi <= 25) return { tone: "good", text: "Normal" };
  if (bmi < 30) return { tone: "warn", text: "Overweight – refer to dietician" };
  return { tone: "bad", text: "Obese – refer to dietician" };
}

// Children up to 3 (Tshwane), by age in months.
const CHILD_WEIGHT_BANDS: Array<[number, number, number, number]> = [
  // [months up to, underweight below, healthy up to, overweight up to]
  [24, 7.8, 10, 11.5],
  [36, 9.7, 13, 15],
  [48, 11.3, 15, 17.5],
];
export function childWeightFinding(kg: number, age: PatientAge): Finding | null {
  if (!Number.isFinite(kg) || kg <= 0 || age.months >= 48) return null;
  const [, under, healthy, over] = CHILD_WEIGHT_BANDS.find(([upTo]) => age.months < upTo) as [number, number, number, number];
  if (kg < under) return { tone: "warn", text: "Underweight" };
  if (kg <= healthy) return { tone: "good", text: "Healthy weight" };
  if (kg <= over) return { tone: "warn", text: "Overweight" };
  return { tone: "bad", text: "Obese" };
}

// Tshwane checks head size at 14 weeks (38–43 cm) and 12 months (43.5–48.5 cm).
export function headCircumferenceFinding(cm: number, age: PatientAge): Finding | null {
  if (!Number.isFinite(cm) || cm <= 0) return null;
  const band = age.weeks >= 13 && age.weeks <= 15 ? [38, 43] : age.months === 12 ? [43.5, 48.5] : null;
  if (!band) return null;
  return cm >= band[0] && cm <= band[1]
    ? { tone: "good", text: "Normal size" }
    : { tone: "bad", text: "Abnormal size – refer child" };
}

// Mid-upper arm circumference, children 6–59 months.
export function muacFinding(cm: number, age: PatientAge): Finding | null {
  if (!Number.isFinite(cm) || cm <= 0 || age.months < 6 || age.months >= 60) return null;
  if (cm < 11.5) return { tone: "bad", text: "Severe acute malnutrition" };
  if (cm < 12.5) return { tone: "warn", text: "Moderate acute malnutrition" };
  return { tone: "good", text: "Normal" };
}

export function urinalysisFinding(ticked: number): Finding | null {
  return ticked > 0 ? { tone: "bad", text: "Intervention required" } : null;
}

export function rhesusFinding(value: string): Finding | null {
  if (value === "NEGATIVE") return { tone: "bad", text: "Intervention required – laboratory investigations" };
  if (value === "POSITIVE") return { tone: "good", text: "No intervention required" };
  return null;
}

export const fahrenheitToCelsius = (f: number) => Math.round(((f - 32) * 5) / 9 * 10) / 10;
