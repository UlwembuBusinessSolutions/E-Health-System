import type { QueueLane, VisitReason } from "@/shared/api/queue";

// How queue lines and visit reasons are named across reception, the queue,
// tickets and patient screens. The streams themselves (names, ticket letters,
// colours) come from Settings -> Streams: useServiceStreams().

export const PHARMACY_LETTER = "P";

export interface LaneInfo {
  value: QueueLane;
  label: string;
  letter: string | null;
}

export const VISIT_REASONS: Array<{ value: VisitReason; label: string }> = [
  { value: "NEW_PROBLEM", label: "New problem" },
  { value: "FOLLOW_UP", label: "Follow-up visit" },
  { value: "MEDICATION_COLLECTION", label: "Medication collection" },
  { value: "ROUTINE_VISIT", label: "Routine visit" },
];

export const VISIT_REASON_LABEL: Record<VisitReason, string> = Object.fromEntries(
  VISIT_REASONS.map((reason) => [reason.value, reason.label]),
) as Record<VisitReason, string>;

// "A004" spoken as "A, 0, 0, 4" so speech synthesis doesn't read "A four"
// or "a thousand and four".
export function spokenTokenCode(code: string): string {
  return code.split("").join(" ");
}

export interface SaIdDetails {
  dateOfBirth: string;
  gender: "MALE" | "FEMALE";
  age: number;
  // The 11th digit: 0 is a South African citizen, anything else a permanent resident.
  citizenship: "SA_CITIZEN" | "PERMANENT_RESIDENT";
}

// Same rules as the backend's SouthAfricanIdNumber: 13 digits, a valid check
// digit, and a real date of birth (YYMMDD, century from the current year).
// Returns null for anything that isn't a valid ID number.
export function parseSaIdNumber(idNumber: string, today = new Date()): SaIdDetails | null {
  if (!/^\d{13}$/.test(idNumber)) return null;
  const digits = idNumber.split("").map(Number);
  const oddSum = digits[0] + digits[2] + digits[4] + digits[6] + digits[8] + digits[10];
  const evenNumber = Number(`${digits[1]}${digits[3]}${digits[5]}${digits[7]}${digits[9]}${digits[11]}`) * 2;
  const evenSum = String(evenNumber)
    .split("")
    .reduce((sum, digit) => sum + Number(digit), 0);
  if ((10 - ((oddSum + evenSum) % 10)) % 10 !== digits[12]) return null;

  const yy = Number(idNumber.slice(0, 2));
  const month = Number(idNumber.slice(2, 4));
  const day = Number(idNumber.slice(4, 6));
  const year = (yy <= today.getFullYear() % 100 ? 2000 : 1900) + yy;
  const birth = new Date(Date.UTC(year, month - 1, day));
  if (birth.getUTCFullYear() !== year || birth.getUTCMonth() !== month - 1 || birth.getUTCDate() !== day) return null;

  let age = today.getFullYear() - year;
  if (today.getMonth() + 1 < month || (today.getMonth() + 1 === month && today.getDate() < day)) age -= 1;
  return {
    dateOfBirth: `${year}-${idNumber.slice(2, 4)}-${idNumber.slice(4, 6)}`,
    gender: Number(idNumber.slice(6, 10)) < 5000 ? "FEMALE" : "MALE",
    age,
    citizenship: idNumber[10] === "0" ? "SA_CITIZEN" : "PERMANENT_RESIDENT",
  };
}

// 0821234567 / 082 123 4567 / +27821234567, as the backend accepts.
export function isSaMobileNumber(value: string): boolean {
  const digits = value.replace(/[\s()-]/g, "");
  return /^0[6-8]\d{8}$/.test(digits) || /^\+?27[6-8]\d{8}$/.test(digits);
}
