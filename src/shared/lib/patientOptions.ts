import type {
  DependantRelationship,
  EmploymentStatus,
  GenderIdentity,
  MaritalStatus,
  NextOfKinRelationship,
  PersonTitle,
  PopulationGroup,
  Province,
} from "@/shared/api/patientRegistration";
import { COUNTRIES, SOUTH_AFRICA_CODE, type Country } from "./countries";

// Choices for Patient Registration's extra details. Values for the coded
// fields match the backend enums (and V62's CHECK constraints).

type Option<T extends string> = { value: T; label: string };

export const TITLE_OPTIONS: Option<PersonTitle>[] = [
  { value: "MR", label: "Mr" },
  { value: "MRS", label: "Mrs" },
  { value: "MS", label: "Ms" },
  { value: "MISS", label: "Miss" },
  { value: "DR", label: "Dr" },
  { value: "PROF", label: "Prof" },
];

// Gender, asked of every patient (Tshwane: Male / Female / Nonbinary). Their
// sex is separate: from the SA ID number, or entered for a patient without one.
export const GENDER_OPTIONS: Option<GenderIdentity>[] = [
  { value: "MALE", label: "Male" },
  { value: "FEMALE", label: "Female" },
  { value: "NON_BINARY", label: "Non-binary" },
  { value: "OTHER", label: "Other" },
  { value: "PREFER_NOT_TO_SAY", label: "Prefer not to say" },
];

export const MARITAL_STATUS_OPTIONS: Option<MaritalStatus>[] = [
  { value: "SINGLE", label: "Single" },
  { value: "MARRIED", label: "Married" },
  { value: "COHABITING", label: "Living together" },
  { value: "SEPARATED", label: "Separated" },
  { value: "DIVORCED", label: "Divorced" },
  { value: "WIDOWED", label: "Widowed" },
  { value: "UNKNOWN", label: "Unknown" },
];

export const POPULATION_GROUP_OPTIONS: Option<PopulationGroup>[] = [
  { value: "BLACK_AFRICAN", label: "Black African" },
  { value: "COLOURED", label: "Coloured" },
  { value: "INDIAN_ASIAN", label: "Indian / Asian" },
  { value: "WHITE", label: "White" },
  { value: "OTHER", label: "Other" },
  { value: "UNKNOWN", label: "Prefer not to say" },
];

export const PROVINCE_OPTIONS: Option<Province>[] = [
  { value: "EASTERN_CAPE", label: "Eastern Cape" },
  { value: "FREE_STATE", label: "Free State" },
  { value: "GAUTENG", label: "Gauteng" },
  { value: "KWAZULU_NATAL", label: "KwaZulu-Natal" },
  { value: "LIMPOPO", label: "Limpopo" },
  { value: "MPUMALANGA", label: "Mpumalanga" },
  { value: "NORTHERN_CAPE", label: "Northern Cape" },
  { value: "NORTH_WEST", label: "North West" },
  { value: "WESTERN_CAPE", label: "Western Cape" },
];

export const EMPLOYMENT_STATUS_OPTIONS: Option<EmploymentStatus>[] = [
  { value: "EMPLOYED", label: "Employed" },
  { value: "SELF_EMPLOYED", label: "Self-employed" },
  { value: "CASUAL", label: "Casual / piece work" },
  { value: "UNEMPLOYED", label: "Unemployed" },
  { value: "STUDENT", label: "Student / learner" },
  { value: "PENSIONER", label: "Pensioner" },
  { value: "OTHER", label: "Other" },
];

export const NEXT_OF_KIN_RELATIONSHIP_OPTIONS: Option<NextOfKinRelationship>[] = [
  { value: "SPOUSE", label: "Spouse" },
  { value: "PARTNER", label: "Partner" },
  { value: "PARENT", label: "Parent" },
  { value: "CHILD", label: "Child" },
  { value: "SIBLING", label: "Brother / sister" },
  { value: "GRANDPARENT", label: "Grandparent" },
  { value: "RELATIVE", label: "Other relative" },
  { value: "FRIEND", label: "Friend" },
  { value: "OTHER", label: "Other" },
];

// The 12 official languages of South Africa, plus Other.
export const LANGUAGE_OPTIONS: Option<string>[] = [
  "Afrikaans",
  "English",
  "isiNdebele",
  "isiXhosa",
  "isiZulu",
  "Sepedi",
  "Sesotho",
  "Setswana",
  "SiSwati",
  "Tshivenda",
  "Xitsonga",
  "South African Sign Language",
  "Other",
].map((language) => ({ value: language, label: language }));

export const RELIGION_OPTIONS: Option<string>[] = [
  "Christianity",
  "Islam",
  "Hinduism",
  "Judaism",
  "Buddhism",
  "Traditional African",
  "None",
  "Other",
  "Prefer not to say",
].map((religion) => ({ value: religion, label: religion }));

export function optionLabel<T extends string>(options: Option<T>[], value: T | null | undefined): string {
  if (!value) return "";
  return options.find((option) => option.value === value)?.label ?? value;
}

// "Is the patient employed?" Yes is one of these three (and opens the
// employer details); no is one of the rest.
const EMPLOYED_STATUSES: string[] = ["EMPLOYED", "SELF_EMPLOYED", "CASUAL"];
export const EMPLOYED_OPTIONS: Option<EmploymentStatus>[] = EMPLOYMENT_STATUS_OPTIONS.filter((o) =>
  EMPLOYED_STATUSES.includes(o.value),
);
export const NOT_EMPLOYED_OPTIONS: Option<EmploymentStatus>[] = EMPLOYMENT_STATUS_OPTIONS.filter(
  (o) => !EMPLOYED_STATUSES.includes(o.value),
);
export function isEmployed(status: string | null | undefined): boolean {
  return !!status && EMPLOYED_STATUSES.includes(status);
}

// Countries are stored by their ISO code (see countries.ts).
export const SOUTH_AFRICA = SOUTH_AFRICA_CODE;
const toOption = (country: Country): Option<string> => ({ value: country.code, label: country.name });
// Every country and territory, South Africa first (where a workplace usually is).
export const COUNTRY_OPTIONS: Option<string>[] = [
  ...COUNTRIES.filter((c) => c.code === SOUTH_AFRICA_CODE),
  ...COUNTRIES.filter((c) => c.code !== SOUTH_AFRICA_CODE),
].map(toOption);
// A permanent resident's citizenship: never South Africa (their ID number says
// they are not a citizen).
export const OTHER_COUNTRY_OPTIONS: Option<string>[] = COUNTRIES.filter((c) => c.code !== SOUTH_AFRICA_CODE).map(
  toOption,
);

// South Africa's nine provinces by name, for a workplace address (which can
// be in another country, so its province is kept as text).
export const SA_PROVINCE_NAME_OPTIONS: Option<string>[] = PROVINCE_OPTIONS.map((p) => ({
  value: p.label,
  label: p.label,
}));


// Common South African medical schemes, suggested as the provider is typed
// (the City of Tshwane's list is GEMS, Bonitas, Momentum, Discovery and
// Bestmed). Any other scheme can still be typed.
export const MEDICAL_AID_SCHEMES: string[] = [
  "GEMS",
  "Bonitas",
  "Momentum Health",
  "Discovery Health",
  "Bestmed",
  "Medshield",
  "Fedhealth",
  "Bankmed",
  "Polmed",
  "Medihelp",
  "Profmed",
  "KeyHealth",
  "CompCare",
  "Sizwe Hosmed",
  "LA Health",
];

// The provider suggestions: the medical aids patients here already have (most
// used first, so a scheme typed in once is offered next time), then the
// common schemes above that nobody has used yet.
export function medicalAidSuggestions(alreadyUsed: string[]): string[] {
  const seen = new Set(alreadyUsed.map((name) => name.toLowerCase()));
  return [...alreadyUsed, ...MEDICAL_AID_SCHEMES.filter((name) => !seen.has(name.toLowerCase()))];
}

// Who a dependant is to the patient: the City of Tshwane's list ("Legal
// Guardian" there is someone in the patient's legal care).
export const DEPENDANT_RELATIONSHIP_OPTIONS: Option<DependantRelationship>[] = [
  { value: "CHILD", label: "Child" },
  { value: "SPOUSE", label: "Spouse" },
  { value: "PARENT", label: "Parent" },
  { value: "SIBLING", label: "Brother / sister" },
  { value: "GRANDCHILD", label: "Grandchild" },
  { value: "GRANDPARENT", label: "Grandparent" },
  { value: "NIECE", label: "Niece" },
  { value: "NEPHEW", label: "Nephew" },
  { value: "AUNT", label: "Aunt" },
  { value: "UNCLE", label: "Uncle" },
  { value: "CHILD_IN_LAW", label: "Son- / daughter-in-law" },
  { value: "PARENT_IN_LAW", label: "Parent-in-law" },
  { value: "LEGAL_WARD", label: "Legal ward (in the patient's care)" },
  { value: "FRIEND", label: "Friend" },
  { value: "OTHER", label: "Other" },
];
