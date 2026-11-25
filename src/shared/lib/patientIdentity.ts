import type { CitizenshipStatus } from "@/shared/api/patients";

// The document a patient is identified by: an SA ID number for a South
// African; a passport or asylum/refugee permit for a Non-South African; none
// for a Non-Documented patient.
export function identityDocument(p: {
  idNumber: string | null;
  passportNumber: string | null;
  asylumNumber?: string | null;
}): string {
  if (p.idNumber) return `ID ${p.idNumber}`;
  if (p.passportNumber) return `Passport ${p.passportNumber}`;
  if (p.asylumNumber) return `Asylum permit ${p.asylumNumber}`;
  return "No ID document";
}

export const NATIONALITY_LABEL: Record<CitizenshipStatus, string> = {
  SA_CITIZEN: "South African citizen",
  PERMANENT_RESIDENT: "Permanent resident",
  FOREIGN_NATIONAL: "Non-South African",
  UNDOCUMENTED: "Non-Documented",
};
