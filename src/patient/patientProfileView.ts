import { useQuery } from "@tanstack/react-query";
import { getPatientProfile, listPatientClinics, type PatientProfileDetails } from "@/shared/api/patientRegistration";
import type { CitizenshipStatus } from "@/shared/api/patients";
import { PROVINCE_OPTIONS, optionLabel } from "@/shared/lib/patientOptions";
import { countryName } from "@/shared/lib/countries";

// Shared by the patient record's Demographics and Registration details cards.

export const profileQueryKey = (patientId: string) => ["patients", patientId, "profile"] as const;

export function usePatientProfile(patientId: string) {
  return useQuery({ queryKey: profileQueryKey(patientId), queryFn: () => getPatientProfile(patientId) });
}

// The clinics the patient attends (where they registered first), with file numbers.
export const clinicsQueryKey = (patientId: string) => ["patients", patientId, "clinics"] as const;

export function usePatientClinics(patientId: string) {
  return useQuery({ queryKey: clinicsQueryKey(patientId), queryFn: () => listPatientClinics(patientId) });
}

// The home address as one line: street, suburb, city, province, postal code.
export function fullAddress(street: string | null | undefined, details: PatientProfileDetails | undefined): string {
  return [street, details?.suburb, details?.city, optionLabel(PROVINCE_OPTIONS, details?.province), details?.postalCode]
    .map((part) => part?.trim())
    .filter(Boolean)
    .join(", ");
}

// Where an employed patient works, as one line: street, suburb, city,
// province, area code, country.
export function workplaceAddress(details: PatientProfileDetails | undefined): string {
  return [
    details?.workAddress,
    details?.employerSuburb,
    details?.employerCity,
    details?.employerProvince,
    details?.employerPostalCode,
    countryName(details?.employerCountry),
  ]
    .map((part) => part?.trim())
    .filter(Boolean)
    .join(", ");
}

export function citizenshipText(status: CitizenshipStatus, country: string | null | undefined): string {
  if (status === "SA_CITIZEN") return "South African citizen";
  const standing =
    status === "PERMANENT_RESIDENT" ? "Permanent resident" : status === "FOREIGN_NATIONAL" ? "Non-South African" : "Non-Documented";
  return country ? `${standing} · citizen of ${countryName(country)}` : standing;
}

// Names for the registration details in the record's change history.
export const PROFILE_FIELD_LABEL: Record<string, string> = {
  "profile.title": "Title",
  "profile.maritalStatus": "Marital status",
  "profile.homeLanguage": "Home language",
  "profile.religion": "Religion",
  "profile.populationGroup": "Population group",
  "profile.citizenshipCountry": "Citizenship",
  "profile.alternativeContactNumber": "Alternative number",
  "profile.suburb": "Suburb",
  "profile.city": "City or town",
  "profile.province": "Province",
  "profile.postalCode": "Postal code",
  "profile.ward": "Ward",
  "profile.employmentStatus": "Employment",
  "profile.employerName": "Employer",
  "profile.occupation": "Occupation",
  "profile.workContactNumber": "Work number",
  "profile.workAddress": "Workplace street address",
  "profile.employerEmail": "Work email",
  "profile.employerCountry": "Workplace country",
  "profile.employerProvince": "Workplace province",
  "profile.employerCity": "Workplace city or town",
  "profile.employerSuburb": "Workplace suburb",
  "profile.employerPostalCode": "Workplace area code",
  "profile.genderIdentity": "Gender",
  "profile.hprsNumber": "HPRS number",
};
