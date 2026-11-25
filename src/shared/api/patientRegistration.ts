import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import { queryString } from "./queryString";
import type { Gender } from "./types";
import type { CitizenshipStatus } from "./patients";

// Patient Registration -> Add New Patient: the details captured beyond the
// core patient record (PatientProfileController), the search-before-you-
// register lookup, and the form's live "already used?" checks.

export type PersonTitle = "MR" | "MRS" | "MS" | "MISS" | "DR" | "PROF";
export type MaritalStatus = "SINGLE" | "MARRIED" | "COHABITING" | "SEPARATED" | "DIVORCED" | "WIDOWED" | "UNKNOWN";
export type PopulationGroup = "BLACK_AFRICAN" | "COLOURED" | "INDIAN_ASIAN" | "WHITE" | "OTHER" | "UNKNOWN";
export type Province =
  | "EASTERN_CAPE"
  | "FREE_STATE"
  | "GAUTENG"
  | "KWAZULU_NATAL"
  | "LIMPOPO"
  | "MPUMALANGA"
  | "NORTHERN_CAPE"
  | "NORTH_WEST"
  | "WESTERN_CAPE";
export type GenderIdentity = "MALE" | "FEMALE" | "NON_BINARY" | "OTHER" | "PREFER_NOT_TO_SAY";
export type EmploymentStatus =
  | "EMPLOYED"
  | "SELF_EMPLOYED"
  | "CASUAL"
  | "UNEMPLOYED"
  | "STUDENT"
  | "PENSIONER"
  | "OTHER";
export type NextOfKinRelationship =
  | "SPOUSE"
  | "PARTNER"
  | "PARENT"
  | "CHILD"
  | "SIBLING"
  | "GRANDPARENT"
  | "RELATIVE"
  | "FRIEND"
  | "OTHER";

export interface PatientProfileDetails {
  title?: PersonTitle | null;
  maritalStatus?: MaritalStatus | null;
  homeLanguage?: string | null;
  religion?: string | null;
  populationGroup?: PopulationGroup | null;
  // The ISO code of the country they are a citizen of: ZA for an SA citizen (set
  // from the ID number), another country for a permanent resident.
  citizenshipCountry?: string | null;
  alternativeContactNumber?: string | null;
  suburb?: string | null;
  city?: string | null;
  province?: Province | null;
  postalCode?: string | null;
  ward?: string | null;
  employmentStatus?: EmploymentStatus | null;
  employerName?: string | null;
  occupation?: string | null;
  workContactNumber?: string | null;
  // Where an employed patient works (the street is workAddress). Country is an
  // ISO code; for South Africa the province is one of the nine province names.
  workAddress?: string | null;
  employerEmail?: string | null;
  employerCountry?: string | null;
  employerProvince?: string | null;
  employerCity?: string | null;
  employerSuburb?: string | null;
  employerPostalCode?: string | null;
  // The patient's gender (V69), asked of everyone; their sex is Patient.gender.
  genderIdentity?: GenderIdentity | null;
  // HPRS (Health Patient Registration System) number (V70), shown on Add New Visit.
  hprsNumber?: string | null;
}

export interface NextOfKinInput {
  firstName: string;
  lastName: string;
  relationship: NextOfKinRelationship;
  contactNumber: string;
  address?: string;
}

export interface NextOfKin {
  id: string;
  firstName: string;
  lastName: string;
  relationship: NextOfKinRelationship;
  contactNumber: string;
  address: string | null;
  createdAt: string;
}

// One clinic a patient attends (V67/V68): REGISTERED_HERE is where they were
// first registered; FROM_ANOTHER_CLINIC a clinic they were added to on purpose
// (the same patient and MPI); FIRST_VISIT a clinic added automatically when a
// visit was first opened for them there (e.g. a token at the desk).
// fileNumber is the clinic's paper file, if any.
export type ClinicJoinedHow = "REGISTERED_HERE" | "FROM_ANOTHER_CLINIC" | "FIRST_VISIT";

export interface PatientClinic {
  id: string;
  facilityId: string;
  facilityName: string | null;
  fileNumber: string | null;
  howJoined: ClinicJoinedHow;
  joinedAt: string;
}

export interface PatientProfile {
  profile: PatientProfileDetails;
  nextOfKin: NextOfKin[];
}

// Just enough to recognise someone.
export interface PatientBrief {
  id: string;
  mpiNumber: string;
  firstName: string;
  lastName: string;
  idNumber: string | null;
  dateOfBirth: string;
  gender: Gender;
  contactNumber: string;
  passportNumber: string | null;
  asylumNumber: string | null;
  citizenshipStatus: CitizenshipStatus;
  archived: boolean;
}

// A patient a search or lookup found, with where they were registered and
// every clinic they attend.
export interface RegistrationSearchHit {
  patient: PatientBrief;
  registeredAt: PatientClinic | null;
  clinics: PatientClinic[];
}

export interface RegistrationCheck {
  idNumberRegisteredTo: PatientBrief | null;
  fileNumberUsedBy: PatientBrief | null;
  contactNumberUsedBy: PatientBrief[];
  // A Non-South African's passport or asylum number already registered.
  passportNumberRegisteredTo: PatientBrief | null;
  asylumNumberRegisteredTo: PatientBrief | null;
}

// Name, SA ID, MPI, passport, file number (any clinic) or date of birth.
// Medical aids already given for patients here, most used first, so one typed
// in for a patient is suggested for the next.
export async function listMedicalAidProviders(): Promise<string[]> {
  const response = await apiClient.get<{ items: string[] }>("/api/v1/patients/medical-aid-providers", {
    headers: tenantAuthHeaders(),
  });
  return response.items;
}

export async function checkRegistrationDetails(params: {
  idNumber?: string;
  facilityId?: string;
  fileNumber?: string;
  contactNumber?: string;
  passportNumber?: string;
  asylumNumber?: string;
}): Promise<RegistrationCheck> {
  return apiClient.get<RegistrationCheck>(`/api/v1/patients/registration-check?${queryString(params)}`, {
    headers: tenantAuthHeaders(),
  });
}

export async function getPatientProfile(patientId: string): Promise<PatientProfile> {
  return apiClient.get<PatientProfile>(`/api/v1/patients/${patientId}/profile`, { headers: tenantAuthHeaders() });
}

export async function updatePatientProfile(
  patientId: string,
  profile: PatientProfileDetails,
  reason?: string,
): Promise<PatientProfile> {
  return apiClient.put<PatientProfile>(
    `/api/v1/patients/${patientId}/profile`,
    { profile, reason },
    { headers: tenantAuthHeaders() },
  );
}

export async function addNextOfKin(patientId: string, input: NextOfKinInput): Promise<NextOfKin> {
  return apiClient.post<NextOfKin>(`/api/v1/patients/${patientId}/next-of-kin`, input, {
    headers: tenantAuthHeaders(),
  });
}

export async function removeNextOfKin(patientId: string, nextOfKinId: string): Promise<void> {
  await apiClient.delete(`/api/v1/patients/${patientId}/next-of-kin/${nextOfKinId}`, {
    headers: tenantAuthHeaders(),
  });
}

// ---- The clinics a patient attends (V67) -----------------------------------

export async function listPatientClinics(
  patientId: string,
): Promise<{ registeredAt: PatientClinic | null; clinics: PatientClinic[] }> {
  const response = await apiClient.get<{ registeredAt?: PatientClinic; items: PatientClinic[] }>(
    `/api/v1/patients/${patientId}/clinics`,
    { headers: tenantAuthHeaders() },
  );
  return { registeredAt: response.registeredAt ?? null, clinics: response.items };
}

// "Add to this clinic" for a patient from another clinic (optionally with
// the file number it opens), or a file number for a clinic they already
// attend without one.
export async function joinClinic(patientId: string, facilityId: string, fileNumber?: string): Promise<PatientClinic> {
  return apiClient.post<PatientClinic>(
    `/api/v1/patients/${patientId}/clinics`,
    { facilityId, fileNumber: fileNumber?.trim() || undefined },
    { headers: tenantAuthHeaders() },
  );
}

// "Is the patient from another clinic?": an exact lookup. PASSPORT_NUMBER also
// matches an asylum / refugee permit number; FILE_NUMBER searches every clinic.
export type LookupBy = "ID_NUMBER" | "MPI_NUMBER" | "FILE_NUMBER" | "PASSPORT_NUMBER";

export async function lookupPatients(by: LookupBy, value: string): Promise<RegistrationSearchHit[]> {
  const response = await apiClient.get<{ items: RegistrationSearchHit[] }>(
    `/api/v1/patients/lookup?${queryString({ by, value })}`,
    { headers: tenantAuthHeaders() },
  );
  return response.items;
}

// ---- Dependants (V65) -------------------------------------------------------

export type DependantRelationship =
  | "CHILD"
  | "SPOUSE"
  | "PARENT"
  | "SIBLING"
  | "GRANDCHILD"
  | "GRANDPARENT"
  | "NIECE"
  | "NEPHEW"
  | "AUNT"
  | "UNCLE"
  | "CHILD_IN_LAW"
  | "PARENT_IN_LAW"
  | "LEGAL_WARD"
  | "FRIEND"
  | "OTHER";

// idNumber, or else dateOfBirth, or else ageYears gives the date of birth.
export interface DependantInput {
  firstName: string;
  lastName: string;
  idNumber?: string;
  dateOfBirth?: string;
  ageYears?: number;
  relationship: DependantRelationship;
  relationshipOther?: string;
  dependantCode?: string;
}

// ageYears is today's age; dateOfBirthEstimated when it came from an age given
// at the desk rather than an ID number or a birth date.
export interface Dependant {
  id: string;
  firstName: string;
  lastName: string;
  idNumber: string | null;
  dateOfBirth: string | null;
  dateOfBirthEstimated: boolean;
  ageYears: number | null;
  relationship: DependantRelationship;
  relationshipOther: string | null;
  dependantCode: string | null;
  createdAt: string;
}

export async function listDependants(patientId: string): Promise<Dependant[]> {
  const response = await apiClient.get<{ items: Dependant[] }>(`/api/v1/patients/${patientId}/dependants`, {
    headers: tenantAuthHeaders(),
  });
  return response.items;
}

export async function addDependant(patientId: string, input: DependantInput): Promise<Dependant> {
  return apiClient.post<Dependant>(`/api/v1/patients/${patientId}/dependants`, input, {
    headers: tenantAuthHeaders(),
  });
}

export async function removeDependant(patientId: string, dependantId: string): Promise<void> {
  await apiClient.delete(`/api/v1/patients/${patientId}/dependants/${dependantId}`, {
    headers: tenantAuthHeaders(),
  });
}
