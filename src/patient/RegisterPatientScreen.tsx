import { useEffect, useRef, useState, type ComponentType, type ReactNode } from "react";
import { useFieldArray, useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useLocation, useNavigate, useSearchParams } from "react-router-dom"; // OFFLINE: useLocation
import { motion } from "framer-motion";
import clsx from "clsx";
import {
  AlertCircle,
  ArrowLeft,
  Baby,
  BookUser,
  Building2,
  CheckCircle2,
  CloudOff, // OFFLINE
  CreditCard,
  FileText,
  Globe,
  Hash,
  HeartPulse,
  Image as ImageIcon,
  Loader2,
  Mail,
  MapPin,
  Phone,
  Plus,
  Upload,
  User,
  Users,
  X,
} from "lucide-react";
import { registerPatientSchema, type RegisterPatientValues } from "./validation";
import type { Gender } from "@/shared/api/types";
import {
  addGuardian,
  registerPatient,
  uploadGuardianSignature,
  uploadPatientDocument,
  validateDocumentFile,
  type GuardianRelationship,
  type Patient,
  type PatientDocumentType,
  type Nationality,
  type RegisterPatientPayload, // OFFLINE
} from "@/shared/api/patients";
import { ApiError } from "@/shared/api/client";
import { Input } from "@/shared/components/Input";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { FormRow } from "@/shared/components/FormRow";
import { Select } from "@/shared/components/Select";
import { Switch } from "@/shared/components/Switch";
import { SignaturePad } from "@/shared/components/SignaturePad";
import { PhotoCapture } from "@/shared/components/PhotoCapture";
import { FingerprintSaveStatus, FingerprintSection, useFingerprintFollowUp } from "@/shared/fingerprint/FingerprintSection";
import { draftHasFingers, draftProblem, EMPTY_DRAFT, type FingerprintDraft } from "@/shared/fingerprint/draft";
import { useOffline } from "@/offline/OfflineContext"; // OFFLINE
import { completeTokenRegistration, getQueueToken } from "@/shared/api/queue";
import { TokenLinkStatus, WalkInTokenBanner } from "@/reception/WalkInTokenBanner";
import {
  checkRegistrationDetails,
  type DependantInput,
  type DependantRelationship,
  type EmploymentStatus,
  type GenderIdentity,
  type LookupBy,
  type NextOfKinRelationship,
  type PatientProfileDetails,
} from "@/shared/api/patientRegistration";
import {
  COUNTRY_OPTIONS,
  DEPENDANT_RELATIONSHIP_OPTIONS,
  EMPLOYED_OPTIONS,
  GENDER_OPTIONS,
  LANGUAGE_OPTIONS,
  MARITAL_STATUS_OPTIONS,
  NEXT_OF_KIN_RELATIONSHIP_OPTIONS,
  NOT_EMPLOYED_OPTIONS,
  OTHER_COUNTRY_OPTIONS,
  POPULATION_GROUP_OPTIONS,
  PROVINCE_OPTIONS,
  RELIGION_OPTIONS,
  SA_PROVINCE_NAME_OPTIONS,
  SOUTH_AFRICA,
  TITLE_OPTIONS,
  isEmployed,
} from "@/shared/lib/patientOptions";
import { countryName } from "@/shared/lib/countries";
import { citySuggestions, suburbSuggestions } from "@/shared/lib/saPlaces";
import { MEDICAL_AID_PROVIDERS_KEY, useMedicalAidSuggestions } from "@/shared/lib/useMedicalAidSuggestions";
import { parseSaIdNumber } from "@/shared/lib/queueStreams";
import { ChoiceChips } from "@/shared/components/ChoiceChips";
import { generateUUID } from "@/utils/uuid"; // OFFLINE

const MAX_GUARDIANS = 5;

const RELATIONSHIP_OPTIONS: { value: GuardianRelationship; label: string }[] = [
  { value: "PARENT", label: "Parent" },
  { value: "LEGAL_GUARDIAN", label: "Legal guardian" },
  { value: "GRANDPARENT", label: "Grandparent" },
  { value: "SIBLING", label: "Sibling" },
  { value: "OTHER", label: "Other" },
];

interface StagedGuardian {
  key: string;
  firstName: string;
  lastName: string;
  relationship: GuardianRelationship | "";
  contactNumber: string;
  idNumber: string;
  email: string;
  signature: Blob | null;
}

function emptyGuardian(): StagedGuardian {
  return {
    key: generateUUID(), // OFFLINE: crypto.randomUUID is undefined on insecure origins
    firstName: "",
    lastName: "",
    relationship: "",
    contactNumber: "",
    idNumber: "",
    email: "",
    signature: null,
  };
}

// A row is "started" once anything's been typed into it — an untouched row
// (the one every toggle-on begins with) is skipped by validation rather
// than demanding required fields on a guardian nobody meant to add yet.
function isGuardianStarted(g: StagedGuardian): boolean {
  return !!(g.firstName || g.lastName || g.relationship || g.contactNumber || g.idNumber || g.email);
}

function validateGuardians(list: StagedGuardian[]): string | null {
  for (const g of list) {
    if (!isGuardianStarted(g)) continue;
    if (!g.firstName.trim() || !g.lastName.trim() || !g.relationship || !g.contactNumber.trim()) {
      return "Each guardian needs a first name, last name, relationship, and contact number.";
    }
  }
  return null;
}

function formatFileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function fileTypeIcon(type: string): ComponentType<{ className?: string; "aria-hidden"?: boolean }> {
  return type.startsWith("image/") ? ImageIcon : FileText;
}

// Stages a file locally (nothing uploads yet — the patient this would
// attach to doesn't exist until the form actually submits), as a dropzone
// that turns into a compact filled row once a file lands.
function DocumentPickerField({
  label,
  icon: LabelIcon,
  file,
  onChange,
}: {
  label: string;
  icon: ComponentType<{ className?: string; "aria-hidden"?: boolean }>;
  file: File | null;
  onChange: (file: File | null) => void;
}) {
  const inputRef = useRef<HTMLInputElement>(null);
  const [isDragOver, setIsDragOver] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const open = () => inputRef.current?.click();
  const FileIcon = file ? fileTypeIcon(file.type) : null;

  // Same checks PatientDocumentService.upload() and the global multipart
  // limit enforce server-side, caught before a round trip (and, unlike the
  // <input accept>, actually covers a dropped file too).
  const pick = (candidate: File) => {
    const message = validateDocumentFile(candidate);
    setError(message);
    if (!message) onChange(candidate);
  };

  return (
    <div className="flex flex-col gap-1.5">
      <span className="flex items-center gap-1.5 text-[13px] font-medium text-text-primary">
        <LabelIcon className="size-3.5 text-text-secondary" aria-hidden />
        {label}
      </span>
      {file && FileIcon ? (
        <div className="flex h-11 items-center justify-between gap-2 rounded-lg border border-border-strong bg-surface-raised px-3.5">
          <span className="flex min-w-0 items-center gap-2 text-[13.5px] text-text-primary">
            <FileIcon className="size-4 shrink-0 text-text-secondary" aria-hidden />
            <span className="truncate">{file.name}</span>
          </span>
          <span className="flex shrink-0 items-center gap-2.5">
            <span className="text-[12px] text-text-secondary">{formatFileSize(file.size)}</span>
            <button
              type="button"
              onClick={() => {
                onChange(null);
                setError(null);
              }}
              aria-label={`Remove ${label.toLowerCase()}`}
              className="text-text-secondary transition-colors duration-150 hover:text-danger-600"
            >
              <X className="size-4" aria-hidden />
            </button>
          </span>
        </div>
      ) : (
        <div
          role="button"
          tabIndex={0}
          onClick={open}
          onKeyDown={(e) => {
            if (e.key === "Enter" || e.key === " ") open();
          }}
          onDragOver={(e) => {
            e.preventDefault();
            setIsDragOver(true);
          }}
          onDragLeave={() => setIsDragOver(false)}
          onDrop={(e) => {
            e.preventDefault();
            setIsDragOver(false);
            const dropped = e.dataTransfer.files?.[0];
            if (dropped) pick(dropped);
          }}
          className={clsx(
            "flex h-11 cursor-pointer items-center justify-center gap-1.5 rounded-lg border border-dashed px-3.5 text-[13px] transition-colors duration-150",
            isDragOver
              ? "border-brand-400 bg-brand-50 text-brand-700"
              : error
                ? "border-danger-500/50 bg-danger-50 text-danger-600"
                : "border-border-strong bg-surface-sunken/60 text-text-secondary hover:bg-surface-sunken",
          )}
        >
          <Upload className="size-4 shrink-0" aria-hidden />
          Drop file, or <span className="font-medium text-brand-600">browse</span>
        </div>
      )}
      {error && (
        <p role="alert" className="text-[12px] text-danger-600">
          {error}
        </p>
      )}
      <input
        ref={inputRef}
        type="file"
        accept="application/pdf,image/jpeg,image/png"
        className="sr-only"
        onChange={(e) => {
          const selected = e.target.files?.[0];
          e.target.value = "";
          if (selected) pick(selected);
        }}
      />
    </div>
  );
}

// One titled group of the registration form (Identity, Contact details,
// Home address, Employment, ...), so related details sit together.
function FormSection({
  title,
  hint,
  first,
  children,
}: {
  title: string;
  hint?: string;
  first?: boolean;
  children: ReactNode;
}) {
  return (
    <section className={clsx("flex flex-col gap-4", !first && "border-t border-border-subtle pt-5")}>
      <div>
        <h3 className="text-[15px] font-semibold text-text-primary">{title}</h3>
        {hint && <p className="mt-0.5 text-[12.5px] text-text-secondary">{hint}</p>}
      </div>
      {children}
    </section>
  );
}

const YES_NO = [
  { value: "YES" as const, label: "Yes" },
  { value: "NO" as const, label: "No" },
];

// Tshwane's three choices.
const NATIONALITY_OPTIONS: Array<{ value: Nationality; label: string }> = [
  { value: "SOUTH_AFRICAN", label: "South African" },
  { value: "NON_SOUTH_AFRICAN", label: "Non-South African" },
  { value: "NON_DOCUMENTED", label: "Non-Documented" },
];

const SEX_OPTIONS: Array<{ value: Gender; label: string }> = [
  { value: "MALE", label: "Male" },
  { value: "FEMALE", label: "Female" },
  { value: "OTHER", label: "Other" },
];

// "Already registered to ..." under an ID, passport or permit number: the
// form can't register the same person twice.
function TakenAlert({
  what,
  by,
  onUseExisting,
}: {
  what: string;
  by: { id: string; firstName: string; lastName: string; mpiNumber: string };
  onUseExisting?: () => void;
}) {
  return (
    <div
      role="alert"
      className="-mt-2 flex flex-wrap items-center justify-between gap-2 rounded-lg border border-critical-500/30 bg-critical-50 px-3.5 py-2.5 text-[13px] text-critical-600"
    >
      <span>
        {what} is already registered to {by.firstName} {by.lastName} (<span className="font-mono">{by.mpiNumber}</span>).
      </span>
      <span className="flex flex-wrap gap-3">
        {onUseExisting && (
          <button type="button" onClick={onUseExisting} className="font-semibold underline-offset-2 hover:underline">
            Add them to this clinic instead
          </button>
        )}
        <Link to={`/app/patients/${by.id}`} className="font-semibold underline-offset-2 hover:underline">
          Open their record
        </Link>
      </span>
    </div>
  );
}

const EMPLOYER_FIELDS = [
  "occupation",
  "employerName",
  "workContactNumber",
  "employerEmail",
  "workAddress",
  "employerCountry",
  "employerProvince",
  "employerCity",
  "employerSuburb",
  "employerPostalCode",
] as const;

const MAX_DEPENDANTS = 10;
const EMPTY_DEPENDANT: RegisterPatientValues["dependants"][number] = {
  firstName: "",
  lastName: "",
  idNumber: "",
  age: "",
  relationship: "",
  relationshipOther: "",
  dependantCode: "",
};

// The dependants as the API wants them: only when the patient has some. With a
// valid ID number the age comes from it; otherwise the age given is sent.
function dependantsFrom(v: RegisterPatientValues): DependantInput[] {
  if (v.hasDependants !== "YES") return [];
  return v.dependants.map((d) => {
    const idNumber = d.idNumber.trim();
    return {
      firstName: d.firstName.trim(),
      lastName: d.lastName.trim(),
      idNumber: idNumber || undefined,
      ageYears: !idNumber && d.age ? Number(d.age) : undefined,
      relationship: d.relationship as DependantRelationship,
      relationshipOther: d.relationship === "OTHER" ? d.relationshipOther.trim() : undefined,
      dependantCode: d.dependantCode.trim() || undefined,
    };
  });
}

// Who the patient is, by nationality: a South African's SA ID number (and an
// optional passport); a Non-South African's date of birth, sex, passport
// and/or asylum permit; a Non-Documented patient's date of birth and sex.
function identityFrom(v: RegisterPatientValues) {
  if (v.nationality === "SOUTH_AFRICAN") {
    return {
      nationality: v.nationality,
      idNumber: v.idNumber,
      passportNumber: v.passportNumber || undefined,
      passportExpiry: v.passportExpiry || undefined,
    };
  }
  const foreign = v.nationality === "NON_SOUTH_AFRICAN";
  return {
    nationality: v.nationality,
    dateOfBirth: v.dateOfBirth,
    gender: v.gender as Gender,
    passportNumber: (foreign && v.passportNumber) || undefined,
    passportExpiry: (foreign && v.passportExpiry) || undefined,
    asylumNumber: (foreign && v.asylumNumber) || undefined,
  };
}

// The medical aid as the API wants it: only when the patient has one.
function medicalAidFrom(v: RegisterPatientValues) {
  const has = v.hasMedicalAid === "YES";
  return {
    medicalAidProvider: (has && v.medicalAidProvider.trim()) || undefined,
    medicalAidNumber: (has && v.medicalAidNumber.trim()) || undefined,
  };
}

// Suggestions shown under a city or suburb field (staff can type any place).
function Suggestions({ id, values }: { id: string; values: string[] }) {
  return (
    <datalist id={id}>
      {values.map((value) => (
        <option key={value} value={value} />
      ))}
    </datalist>
  );
}

const idDateFormat = new Intl.DateTimeFormat("en-ZA", { day: "numeric", month: "short", year: "numeric" });
const formatIdDate = (iso: string) => idDateFormat.format(new Date(`${iso}T00:00:00`));

// One repeatable entry — RegisterPatientScreen renders one per staged
// guardian, up to MAX_GUARDIANS. The signature is entirely optional and
// entirely local until the patient (and then this guardian) actually
// exists server-side.
function GuardianEntry({
  index,
  guardian,
  onUpdate,
  onRemove,
  canRemove,
}: {
  index: number;
  guardian: StagedGuardian;
  onUpdate: (patch: Partial<StagedGuardian>) => void;
  onRemove: () => void;
  canRemove: boolean;
}) {
  return (
    <div className="flex flex-col gap-3 rounded-lg border border-border-strong p-4">
      <div className="flex items-center justify-between">
        <span className="text-[13px] font-semibold text-text-primary">Guardian {index + 1}</span>
        {canRemove && (
          <button
            type="button"
            onClick={onRemove}
            aria-label={`Remove guardian ${index + 1}`}
            className="text-text-secondary transition-colors duration-150 hover:text-danger-600"
          >
            <X className="size-4" aria-hidden />
          </button>
        )}
      </div>

      <FormRow>
        <Input
          label="First name"
          required
          placeholder="Sipho"
          value={guardian.firstName}
          onChange={(e) => onUpdate({ firstName: e.target.value })}
        />
        <Input
          label="Last name"
          required
          placeholder="Dlamini"
          value={guardian.lastName}
          onChange={(e) => onUpdate({ lastName: e.target.value })}
        />
      </FormRow>

      <FormRow>
        <Select
          label="Relationship to patient"
          required
          options={RELATIONSHIP_OPTIONS}
          value={guardian.relationship}
          onChange={(e) => onUpdate({ relationship: e.target.value as GuardianRelationship })}
        />
        <Input
          label="Contact number"
          required
          placeholder="+27 82 123 4567"
          value={guardian.contactNumber}
          onChange={(e) => onUpdate({ contactNumber: e.target.value })}
        />
      </FormRow>

      <FormRow>
        <Input
          label="ID number"
          placeholder="Optional"
          inputMode="numeric"
          value={guardian.idNumber}
          onChange={(e) => onUpdate({ idNumber: e.target.value })}
        />
        <Input
          label="Email"
          type="email"
          placeholder="Optional"
          value={guardian.email}
          onChange={(e) => onUpdate({ email: e.target.value })}
        />
      </FormRow>

      <div>
        <span className="mb-1.5 block text-[13px] font-medium text-text-primary">
          Consent to act on the patient's behalf <span className="font-normal text-text-secondary">(optional)</span>
        </span>
        <SignaturePad onChange={(signature) => onUpdate({ signature })} />
      </div>
    </div>
  );
}

// PREG-US-001: "Given a person is not already registered, When I complete
// the registration form with all mandatory fields, Then an EPR is created
// and a unique MPI number is generated." dateOfBirth/gender/citizenship
// aren't form fields at all — PatientController derives all three from
// idNumber alone.
//
// OFFLINE: when the device is offline (or the request never gets an answer),
// the demographics are saved to the encrypted on-device outbox instead and
// synced later via POST /api/v1/patients/sync. Photo, documents and
// guardians can't be queued, so they're skipped offline and added from the
// patient's record after sync.
// Patient Registration -> Add New Patient renders this form with the clinic
// doing the registering (for its file number), whatever the search already
// told us (prefill), and a way back to the search.
interface RegisterPatientScreenProps {
  facilityId?: string;
  facilityName?: string;
  prefill?: Partial<RegisterPatientValues>;
  onBackToSearch?: () => void;
  // The ID / passport number typed belongs to an existing patient: find them
  // and add them to this clinic instead of registering them again.
  onUseExisting?: (by: LookupBy, value: string) => void;
}

const EXTRA_DEFAULTS = {
  fileNumber: "",
  title: "",
  maritalStatus: "",
  homeLanguage: "",
  religion: "",
  populationGroup: "",
  citizenshipCountry: "",
  alternativeContactNumber: "",
  suburb: "",
  city: "",
  province: "",
  postalCode: "",
  ward: "",
  employmentStatus: "",
  employerName: "",
  occupation: "",
  workContactNumber: "",
  workAddress: "",
  employerEmail: "",
  employerCountry: "",
  employerProvince: "",
  employerCity: "",
  employerSuburb: "",
  employerPostalCode: "",
  genderIdentity: "",
  nokFirstName: "",
  nokLastName: "",
  nokRelationship: "",
  nokContactNumber: "",
};

// The extra details as the API wants them: blanks left out, and employer
// details only for an employed patient.
function profileFrom(v: RegisterPatientValues): PatientProfileDetails {
  const pick = (value: string) => (value.trim() ? value.trim() : undefined);
  const employed = isEmployed(v.employmentStatus);
  const id = parseSaIdNumber(v.idNumber.trim());
  return {
    title: (pick(v.title) as PatientProfileDetails["title"]) ?? null,
    maritalStatus: (pick(v.maritalStatus) as PatientProfileDetails["maritalStatus"]) ?? null,
    homeLanguage: pick(v.homeLanguage) ?? null,
    religion: pick(v.religion) ?? null,
    populationGroup: (pick(v.populationGroup) as PatientProfileDetails["populationGroup"]) ?? null,
    citizenshipCountry:
      v.nationality === "SOUTH_AFRICAN" && id?.citizenship === "SA_CITIZEN" ? SOUTH_AFRICA : (pick(v.citizenshipCountry) ?? null),
    alternativeContactNumber: pick(v.alternativeContactNumber) ?? null,
    suburb: pick(v.suburb) ?? null,
    city: pick(v.city) ?? null,
    province: (pick(v.province) as PatientProfileDetails["province"]) ?? null,
    postalCode: pick(v.postalCode) ?? null,
    ward: pick(v.ward) ?? null,
    employmentStatus: (pick(v.employmentStatus) as PatientProfileDetails["employmentStatus"]) ?? null,
    employerName: (employed && pick(v.employerName)) || null,
    occupation: (employed && pick(v.occupation)) || null,
    workContactNumber: (employed && pick(v.workContactNumber)) || null,
    workAddress: (employed && pick(v.workAddress)) || null,
    employerEmail: (employed && pick(v.employerEmail ?? "")) || null,
    employerCountry: (employed && pick(v.employerCountry)) || null,
    employerProvince: (employed && pick(v.employerProvince)) || null,
    employerCity: (employed && pick(v.employerCity)) || null,
    employerSuburb: (employed && pick(v.employerSuburb)) || null,
    employerPostalCode: (employed && pick(v.employerPostalCode)) || null,
    genderIdentity: (pick(v.genderIdentity) as PatientProfileDetails["genderIdentity"]) ?? null,
  };
}

export function RegisterPatientScreen({
  facilityId,
  facilityName,
  prefill,
  onBackToSearch,
  onUseExisting,
}: RegisterPatientScreenProps = {}) {
  const navigate = useNavigate();
  // OFFLINE
  const offline = useOffline();
  const location = useLocation();
  const resend = (
    location.state as { resend?: { clientRecordId: string; values: RegisterPatientPayload } } | null
  )?.resend;
  const [savedOffline, setSavedOffline] = useState<{ name: string; skipped: boolean } | null>(null);

  const [formError, setFormError] = useState<string | null>(null);
  const [photoFile, setPhotoFile] = useState<File | null>(null);
  const [fingerprintDraft, setFingerprintDraft] = useState<FingerprintDraft>(EMPTY_DRAFT);
  const fingerprints = useFingerprintFollowUp();
  const [idCopyFile, setIdCopyFile] = useState<File | null>(null);
  const [birthCertificateFile, setBirthCertificateFile] = useState<File | null>(null);
  const [medicalAidCardFile, setMedicalAidCardFile] = useState<File | null>(null);
  const [documentUploadStatus, setDocumentUploadStatus] = useState<"idle" | "uploading" | "done" | "error">("idle");
  const [documentUploadError, setDocumentUploadError] = useState<string | null>(null);
  const [guardiansEnabled, setGuardiansEnabled] = useState(false);
  const [guardians, setGuardians] = useState<StagedGuardian[]>([]);
  const [guardianUploadStatus, setGuardianUploadStatus] = useState<"idle" | "uploading" | "done" | "error">("idle");
  const [guardianUploadError, setGuardianUploadError] = useState<string | null>(null);

  const toggleGuardians = (enabled: boolean) => {
    setGuardiansEnabled(enabled);
    if (enabled && guardians.length === 0) setGuardians([emptyGuardian()]);
  };

  const updateGuardian = (key: string, patch: Partial<StagedGuardian>) => {
    setGuardians((list) => list.map((g) => (g.key === key ? { ...g, ...patch } : g)));
  };

  // Opened from a walk-in's queue token (Reception -> Register patient): the
  // names and ID number they gave at the desk are filled in, and once they
  // are registered the same token is linked to them (they keep their place).
  const [searchParams] = useSearchParams();
  const fromToken = searchParams.get("fromToken");
  const queryClient = useQueryClient();
  const walkInQuery = useQuery({
    queryKey: ["queue-token", fromToken],
    queryFn: () => getQueueToken(fromToken as string),
    enabled: !!fromToken,
  });
  const walkIn = walkInQuery.data;
  const linkTokenMutation = useMutation({
    mutationFn: (patientId: string) => completeTokenRegistration(fromToken as string, patientId),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["queue"] }),
  });
  const prefilledFromToken = useRef(false);

  const {
    register,
    control,
    handleSubmit,
    reset, // OFFLINE
    getValues,
    setValue,
    watch,
    formState: { errors, isSubmitting },
  } = useForm<RegisterPatientValues>({
    resolver: zodResolver(registerPatientSchema),
    // OFFLINE: a "Correct & resend" from the Sync page prefills the form.
    defaultValues: {
      firstName: resend?.values.firstName ?? prefill?.firstName ?? "",
      lastName: resend?.values.lastName ?? prefill?.lastName ?? "",
      nationality: resend?.values.nationality ?? prefill?.nationality ?? "SOUTH_AFRICAN",
      idNumber: resend?.values.idNumber ?? prefill?.idNumber ?? "",
      dateOfBirth: "",
      gender: "",
      asylumNumber: "",
      address: resend?.values.address ?? "",
      contactNumber: resend?.values.contactNumber ?? "",
      email: resend?.values.email ?? "",
      hasMedicalAid: resend ? (resend.values.medicalAidProvider ? "YES" : "NO") : "",
      hasDependants: "",
      dependants: [],
      medicalAidProvider: resend?.values.medicalAidProvider ?? "",
      medicalAidNumber: resend?.values.medicalAidNumber ?? "",
      passportNumber: resend?.values.passportNumber ?? prefill?.passportNumber ?? "",
      passportExpiry: resend?.values.passportExpiry ?? "",
      ...EXTRA_DEFAULTS,
      fileNumber: prefill?.fileNumber ?? "",
    },
  });

  // Live warnings while the form is filled in (debounced): an ID number that
  // is already registered, a file number already used at this clinic, and a
  // mobile number other patients also give.
  const [watchedId, watchedContact, watchedFile, nationality, watchedPassport, watchedAsylum, watchedDob] = watch([
    "idNumber",
    "contactNumber",
    "fileNumber",
    "nationality",
    "passportNumber",
    "asylumNumber",
    "dateOfBirth",
  ]);
  const southAfrican = nationality === "SOUTH_AFRICAN";
  const foreign = nationality === "NON_SOUTH_AFRICAN";
  const [checkParams, setCheckParams] = useState({
    idNumber: "",
    contactNumber: "",
    fileNumber: "",
    passportNumber: "",
    asylumNumber: "",
  });
  useEffect(() => {
    const timeout = setTimeout(
      () =>
        setCheckParams({
          idNumber: southAfrican && /^\d{13}$/.test(watchedId?.trim() ?? "") ? watchedId.trim() : "",
          contactNumber: /^\+?\d{9,15}$/.test(watchedContact?.trim() ?? "") ? watchedContact.trim() : "",
          fileNumber: facilityId ? (watchedFile?.trim() ?? "") : "",
          passportNumber: foreign && (watchedPassport?.trim().length ?? 0) >= 5 ? watchedPassport.trim() : "",
          asylumNumber: foreign && (watchedAsylum?.trim().length ?? 0) >= 5 ? watchedAsylum.trim() : "",
        }),
      400,
    );
    return () => clearTimeout(timeout);
  }, [watchedId, watchedContact, watchedFile, watchedPassport, watchedAsylum, southAfrican, foreign, facilityId]);
  const liveCheck = useQuery({
    queryKey: ["registration-check", checkParams, facilityId],
    queryFn: () => checkRegistrationDetails({ ...checkParams, facilityId }),
    enabled: offline.isOnline && Object.values(checkParams).some(Boolean),
  });
  const passportTakenBy = checkParams.passportNumber ? liveCheck.data?.passportNumberRegisteredTo ?? null : null;
  const asylumTakenBy = checkParams.asylumNumber ? liveCheck.data?.asylumNumberRegisteredTo ?? null : null;
  // Age shown next to a date of birth typed at the desk.
  const typedAge = (() => {
    if (!watchedDob) return null;
    const born = new Date(`${watchedDob}T00:00:00`);
    const now = new Date();
    let age = now.getFullYear() - born.getFullYear();
    if (now.getMonth() < born.getMonth() || (now.getMonth() === born.getMonth() && now.getDate() < born.getDate())) age--;
    return age >= 0 ? age : null;
  })();
  // What the ID number says: date of birth, sex and citizenship. An SA
  // citizen's citizenship is South Africa; a permanent resident is asked which
  // country they are a citizen of.
  const idDetails = southAfrican ? parseSaIdNumber(watchedId?.trim() ?? "") : null;
  const idCitizenship = idDetails?.citizenship;
  useEffect(() => {
    if (idCitizenship === "SA_CITIZEN") setValue("citizenshipCountry", SOUTH_AFRICA);
    else if (nationality !== "NON_DOCUMENTED" && getValues("citizenshipCountry") === SOUTH_AFRICA) {
      setValue("citizenshipCountry", "");
    }
  }, [idCitizenship, nationality, setValue, getValues]);
  // A different nationality asks different questions: start citizenship afresh.
  const chooseNationality = (next: Nationality) => {
    if (next === nationality) return;
    setValue("nationality", next);
    setValue("citizenshipCountry", "");
  };

  // Gender starts as the patient's sex (read from the ID number, or as chosen
  // for a patient without one) until staff choose otherwise.
  const genderTouched = useRef(false);
  const chosenSex = watch("gender");
  const sexForGender = southAfrican ? (idDetails?.gender ?? "") : (chosenSex ?? "");
  useEffect(() => {
    if (!genderTouched.current && sexForGender) setValue("genderIdentity", sexForGender);
  }, [sexForGender, setValue]);
  const genderIdentity = watch("genderIdentity");

  // "Is the patient employed?" Yes opens the employer details (the workplace
  // starts in South Africa); No clears them.
  const [employmentStatus, employerCountry, employerProvince, employerCity, homeProvince, homeCity] = watch([
    "employmentStatus",
    "employerCountry",
    "employerProvince",
    "employerCity",
    "province",
    "city",
  ]);
  const employed = employmentStatus ? isEmployed(employmentStatus) : null;
  const employerInSouthAfrica = employerCountry === SOUTH_AFRICA;
  const answerEmployed = (yes: boolean) => {
    if (yes === employed) return;
    setValue("employmentStatus", yes ? "EMPLOYED" : "UNEMPLOYED");
    for (const field of EMPLOYER_FIELDS) setValue(field, "");
    if (yes) setValue("employerCountry", SOUTH_AFRICA);
  };
  // "Does the patient have medical aid?" No clears the provider, number and card.
  const hasMedicalAid = watch("hasMedicalAid");
  const answerMedicalAid = (answer: "YES" | "NO") => {
    setValue("hasMedicalAid", answer);
    if (answer === "NO") {
      setValue("medicalAidProvider", "");
      setValue("medicalAidNumber", "");
      setMedicalAidCardFile(null);
    }
  };
  // "Does the patient have any dependants?" Yes starts one row (more can be
  // added); No removes them.
  const dependantRows = useFieldArray({ control, name: "dependants" });
  const hasDependants = watch("hasDependants");
  const dependantValues = watch("dependants");
  const answerDependants = (answer: "YES" | "NO") => {
    setValue("hasDependants", answer);
    if (answer === "YES" && dependantRows.fields.length === 0) dependantRows.append(EMPTY_DEPENDANT);
    if (answer === "NO") dependantRows.replace([]);
  };

  // Every medical aid already saved for a patient here is suggested, so one
  // typed in for this patient is offered to the next.
  const medicalAidNames = useMedicalAidSuggestions(hasMedicalAid === "YES" && offline.isOnline);

  // A province chosen from South Africa's list means nothing in another country.
  const chooseEmployerCountry = (code: string) => {
    if ((code === SOUTH_AFRICA) !== employerInSouthAfrica) setValue("employerProvince", "");
    setValue("employerCountry", code);
  };
  const employerProvinceCode = PROVINCE_OPTIONS.find((p) => p.label === employerProvince)?.value;

  const idTakenBy = checkParams.idNumber ? liveCheck.data?.idNumberRegisteredTo ?? null : null;
  const fileTakenBy = checkParams.fileNumber ? liveCheck.data?.fileNumberUsedBy ?? null : null;
  const sharedNumberWith = checkParams.contactNumber ? liveCheck.data?.contactNumberUsedBy ?? [] : [];

  useEffect(() => {
    const intake = walkIn?.intake;
    if (!intake?.walkIn || prefilledFromToken.current) return;
    prefilledFromToken.current = true;
    reset({
      ...getValues(),
      firstName: intake.firstName ?? "",
      lastName: intake.lastName ?? "",
      idNumber: intake.idNumber ?? "",
      // A walk-in without an SA ID number gave their date of birth (and sex) at the desk.
      dateOfBirth: intake.idNumber ? getValues("dateOfBirth") : (intake.dateOfBirth ?? getValues("dateOfBirth")),
      gender: intake.idNumber ? getValues("gender") : (intake.gender ?? getValues("gender")),
      contactNumber: intake.smsMobileNumber?.replace(/^\+27/, "0") ?? getValues("contactNumber"),
    });
  }, [walkIn, reset, getValues]);

  // OFFLINE: form values -> API payload (same mapping the online mutation uses).
  const toPayload = (v: RegisterPatientValues): RegisterPatientPayload => ({
    firstName: v.firstName,
    lastName: v.lastName,
    idNumber: v.idNumber,
    address: v.address,
    contactNumber: v.contactNumber,
    email: v.email || undefined,
    ...medicalAidFrom(v),
    passportNumber: v.passportNumber || undefined,
    passportExpiry: v.passportExpiry || undefined,
  });

  // OFFLINE: encrypt + store on the device. Needs the vault unlocked; asks
  // for the password if it isn't.
  const saveToOutbox = async (values: RegisterPatientValues) => {
    if (values.nationality !== "SOUTH_AFRICAN") {
      setFormError(
        "A patient without an SA ID number can only be registered while online. Try again once the connection is back.",
      );
      return;
    }
    const ok = await offline.requestUnlock();
    if (!ok) {
      setFormError("Unlock offline storage to save this registration on the device.");
      return;
    }
    try {
      await offline.saveOffline(toPayload(values), resend?.clientRecordId);
      const skipped = !!(
        photoFile ||
        draftHasFingers(fingerprintDraft) ||
        idCopyFile ||
        birthCertificateFile ||
        medicalAidCardFile ||
        (guardiansEnabled && guardians.some(isGuardianStarted))
      );
      setSavedOffline({ name: `${values.firstName} ${values.lastName}`, skipped });
    } catch {
      setFormError("Couldn't save this registration on the device. Try again.");
    }
  };

  const mutation = useMutation({
    mutationFn: (values: RegisterPatientValues) =>
      registerPatient({
        firstName: values.firstName,
        lastName: values.lastName,
        ...identityFrom(values),
        address: values.address,
        contactNumber: values.contactNumber,
        email: values.email || undefined,
        ...medicalAidFrom(values),
        facilityId: facilityId || undefined,
        fileNumber: facilityId && values.fileNumber.trim() ? values.fileNumber.trim() : undefined,
        profile: profileFrom(values),
        nextOfKin: values.nokFirstName
          ? [
              {
                firstName: values.nokFirstName.trim(),
                lastName: values.nokLastName.trim(),
                relationship: values.nokRelationship as NextOfKinRelationship,
                contactNumber: values.nokContactNumber.trim(),
              },
            ]
          : [],
        dependants: dependantsFrom(values),
      }),
    onSuccess: (patient: Patient) => {
      if (patient.medicalAidProvider) queryClient.invalidateQueries({ queryKey: MEDICAL_AID_PROVIDERS_KEY });
      if (walkIn?.token.awaitingRegistration) linkTokenMutation.mutate(patient.id);
      fingerprints.saveFor({ kind: "patient", id: patient.id }, fingerprintDraft);
      const staged: { documentType: PatientDocumentType; file: File }[] = [];
      if (photoFile) staged.push({ documentType: "PATIENT_PHOTO", file: photoFile });
      if (idCopyFile) staged.push({ documentType: "ID_COPY", file: idCopyFile });
      if (birthCertificateFile) staged.push({ documentType: "BIRTH_CERTIFICATE", file: birthCertificateFile });
      if (medicalAidCardFile) staged.push({ documentType: "MEDICAL_AID_CARD", file: medicalAidCardFile });
      if (staged.length > 0) {
        // Best-effort, after the patient itself already exists — a document
        // upload failure here shouldn't read as "registration failed," since
        // it didn't; the success screen below surfaces this separately and
        // points at the patient record, where the same upload is always
        // retryable (PatientDetailPage's own Documents card).
        setDocumentUploadStatus("uploading");
        (async () => {
          try {
            for (const { documentType, file } of staged) {
              await uploadPatientDocument(patient.id, documentType, file);
            }
            setDocumentUploadStatus("done");
          } catch (error) {
            setDocumentUploadStatus("error");
            setDocumentUploadError(
              error instanceof ApiError ? error.message : "Couldn't upload one or more documents.",
            );
          }
        })();
      }

      const startedGuardians = guardiansEnabled ? guardians.filter(isGuardianStarted) : [];
      if (startedGuardians.length > 0) {
        // Same best-effort shape as the documents above — each guardian is
        // its own record, then its own optional signature upload, so one
        // guardian's failure doesn't stop the rest from being created.
        setGuardianUploadStatus("uploading");
        (async () => {
          try {
            for (const g of startedGuardians) {
              const created = await addGuardian(patient.id, {
                firstName: g.firstName,
                lastName: g.lastName,
                relationship: g.relationship as GuardianRelationship,
                contactNumber: g.contactNumber,
                idNumber: g.idNumber || undefined,
                email: g.email || undefined,
              });
              if (g.signature) await uploadGuardianSignature(patient.id, created.id, g.signature);
            }
            setGuardianUploadStatus("done");
          } catch (error) {
            setGuardianUploadStatus("error");
            setGuardianUploadError(
              error instanceof ApiError ? error.message : "Couldn't save one or more guardians.",
            );
          }
        })();
      }
    },
    // OFFLINE: an ApiError means the server answered (show its message). Any
    // other failure means the request never got a usable answer (connection
    // dropped mid-submit), so keep the record on the device instead of losing it.
    onError: (error, values) => {
      if (error instanceof ApiError) {
        setFormError(error.message);
      } else {
        void saveToOutbox(values);
      }
    },
  });

  const onSubmit = async (values: RegisterPatientValues) => {
    setFormError(null);
    if (guardiansEnabled) {
      const message = validateGuardians(guardians);
      if (message) {
        setFormError(message);
        return;
      }
    }
    // OFFLINE: offline, or re-sending a corrected record -> straight to the outbox.
    if (!offline.isOnline || resend) {
      // Fingerprints never go into the outbox (biometrics stay off the device);
      // they're captured from the record once it has synced.
      await saveToOutbox(values);
      if (resend) navigate("/app/sync");
      return;
    }
    // Checked before the patient exists, so consent or a poor finger is fixed
    // on this form rather than failing afterwards on the success screen.
    const fingerprintProblem = draftProblem(fingerprintDraft);
    if (fingerprintProblem) {
      setFormError(fingerprintProblem);
      return;
    }
    mutation.mutate(values);
  };

  return (
    <div className="flex w-full flex-col gap-6">
      <div>
        {onBackToSearch && !mutation.isSuccess ? (
          <button
            type="button"
            onClick={onBackToSearch}
            className="inline-flex items-center gap-1.5 text-[13.5px] font-medium text-text-secondary hover:text-text-primary"
          >
            <ArrowLeft className="size-4" aria-hidden />
            Back
          </button>
        ) : (
          <Link
            to="/app/patients"
            className="inline-flex items-center gap-1.5 text-[13.5px] font-medium text-text-secondary hover:text-text-primary"
          >
            <ArrowLeft className="size-4" aria-hidden />
            Back to patients
          </Link>
        )}
      </div>

      {walkIn && !mutation.isSuccess && <WalkInTokenBanner entry={walkIn} />}

      {mutation.isSuccess ? (
        <Card className="p-8">
          <motion.div
            initial={{ opacity: 0, scale: 0.97 }}
            animate={{ opacity: 1, scale: 1 }}
            transition={{ duration: 0.25, ease: "easeOut" }}
            className="flex flex-col items-center gap-3 text-center"
          >
            <span className="flex size-11 items-center justify-center rounded-full bg-success-500/10 text-success-500">
              <CheckCircle2 className="size-6" aria-hidden />
            </span>
            <h3 className="text-[16px] font-semibold text-text-primary">Patient registered</h3>
            <p className="max-w-sm text-[14px] text-text-secondary">
              {mutation.data.firstName} {mutation.data.lastName} is now searchable across the organization.
            </p>
            <p className="rounded-lg bg-surface-sunken px-3 py-1.5 font-mono text-[13px] text-text-primary">
              {mutation.data.mpiNumber}
            </p>

            {documentUploadStatus === "uploading" && (
              <p className="flex items-center gap-1.5 text-[13px] text-text-secondary">
                <Loader2 className="size-3.5 animate-spin" aria-hidden />
                Uploading attached documents…
              </p>
            )}
            {documentUploadStatus === "done" && (
              <p className="flex items-center gap-1.5 text-[13px] text-success-600">
                <CheckCircle2 className="size-3.5" aria-hidden />
                Documents attached.
              </p>
            )}
            {documentUploadStatus === "error" && (
              <p className="flex items-center gap-1.5 text-[13px] text-danger-600">
                <AlertCircle className="size-3.5 shrink-0" aria-hidden />
                {documentUploadError} You can retry from the patient's record.
              </p>
            )}

            {guardianUploadStatus === "uploading" && (
              <p className="flex items-center gap-1.5 text-[13px] text-text-secondary">
                <Loader2 className="size-3.5 animate-spin" aria-hidden />
                Saving guardians…
              </p>
            )}
            {guardianUploadStatus === "done" && (
              <p className="flex items-center gap-1.5 text-[13px] text-success-600">
                <CheckCircle2 className="size-3.5" aria-hidden />
                Guardians saved.
              </p>
            )}
            {guardianUploadStatus === "error" && (
              <p className="flex items-center gap-1.5 text-[13px] text-danger-600">
                <AlertCircle className="size-3.5 shrink-0" aria-hidden />
                {guardianUploadError} You can retry from the patient's record.
              </p>
            )}

            <FingerprintSaveStatus mutation={fingerprints.mutation} retryFrom="the patient's record" />

            {walkIn && (
              <TokenLinkStatus
                tokenCode={walkIn.token.tokenCode}
                mutation={linkTokenMutation}
                onRetry={() => linkTokenMutation.mutate(mutation.data.id)}
              />
            )}

            <div className="mt-2 flex w-full flex-col gap-2">
              {walkIn && (
                <Button size="lg" className="w-full" onClick={() => navigate("/app/reception/queue")}>
                  Back to the queue
                </Button>
              )}
              <Button
                variant={walkIn ? "secondary" : "primary"}
                size="lg"
                className="w-full"
                onClick={() => navigate(`/app/patients/${mutation.data.id}`)}
              >
                View patient record
              </Button>
              <Button
                variant="secondary"
                size="lg"
                className="w-full"
                onClick={() => {
                  // The next patient isn't the walk-in on this token.
                  if (fromToken) navigate("/app/registration/new-patient", { replace: true });
                  linkTokenMutation.reset();
                  mutation.reset();
                  setPhotoFile(null);
                  setIdCopyFile(null);
                  setBirthCertificateFile(null);
                  setMedicalAidCardFile(null);
                  setDocumentUploadStatus("idle");
                  setDocumentUploadError(null);
                  setGuardiansEnabled(false);
                  setGuardians([]);
                  setGuardianUploadStatus("idle");
                  setGuardianUploadError(null);
                  fingerprints.mutation.reset();
                  setFingerprintDraft(EMPTY_DRAFT);
                }}
              >
                Register another patient
              </Button>
            </div>
          </motion.div>
        </Card>
      ) : savedOffline ? (
        // OFFLINE: shown instead of the online success card
        <Card className="p-8">
          <motion.div
            initial={{ opacity: 0, scale: 0.97 }}
            animate={{ opacity: 1, scale: 1 }}
            transition={{ duration: 0.25, ease: "easeOut" }}
            className="flex flex-col items-center gap-3 text-center"
          >
            <span className="flex size-11 items-center justify-center rounded-full bg-amber-50 text-amber-600">
              <CloudOff className="size-6" aria-hidden />
            </span>
            <h3 className="text-[16px] font-semibold text-text-primary">Saved on this device</h3>
            <p className="max-w-sm text-[14px] text-text-secondary">
              {savedOffline.name} is <strong>pending sync</strong>. No MPI number is issued until it syncs. It will
              sync automatically when you're back online.
            </p>
            {savedOffline.skipped && (
              <p className="flex items-center gap-1.5 text-[13px] text-amber-600">
                <AlertCircle className="size-3.5 shrink-0" aria-hidden />
                The photo, documents, guardians and fingerprints weren't included. Add them from the patient's record after syncing.
              </p>
            )}
            <div className="mt-2 flex w-full flex-col gap-2">
              <Button size="lg" className="w-full" onClick={() => navigate("/app/sync")}>
                View pending records
              </Button>
              <Button
                variant="secondary"
                size="lg"
                className="w-full"
                onClick={() => {
                  setSavedOffline(null);
                  reset();
                }}
              >
                Register another patient
              </Button>
            </div>
          </motion.div>
        </Card>
      ) : (
        <Card className="p-6 sm:p-8">
          <div className="mb-6">
            <h2 className="text-[20px] font-semibold text-text-primary">
              {onBackToSearch ? "2. Patient details" : "Add new patient"}
            </h2>
            <p className="mt-1 text-[14px] text-text-secondary">
              A unique MPI number is generated automatically once this form is submitted.
            </p>
          </div>

          <form onSubmit={handleSubmit(onSubmit)} noValidate className="flex flex-col gap-4">
            {/* OFFLINE: banner */}
            {!offline.isOnline && (
              <div
                role="status"
                className="flex items-start gap-2.5 rounded-lg border border-amber-500/30 bg-amber-50 px-3.5 py-2.5 text-[13.5px] text-amber-600"
              >
                <CloudOff className="mt-0.5 size-4 shrink-0" aria-hidden />
                <span>
                  You're offline. The registration will be saved on this device and synced automatically. Photo,
                  documents, guardians and fingerprints can't be attached until it has synced. Add them from the
                  patient's record afterwards.
                </span>
              </div>
            )}

            {formError && (
              <div
                role="alert"
                className="rounded-lg border border-danger-500/30 bg-danger-50 px-3.5 py-2.5 text-[13.5px] text-danger-600"
              >
                {formError}
              </div>
            )}

            <div className="flex flex-col items-center gap-3 rounded-lg border border-border-subtle bg-surface-sunken p-4">
              <p className="text-[13px] font-semibold text-text-secondary">Patient photo (optional)</p>
              <PhotoCapture
                file={photoFile}
                onChange={setPhotoFile}
                disabled={mutation.isPending}
                uploadLabel="Upload photo"
                replaceLabel="Replace photo"
              />
              <p className="max-w-xs text-center text-[12.5px] text-text-secondary">
                Uploaded automatically once the record is created — no separate step. Helps front-desk and clinical
                staff confirm identity at a glance.
              </p>
            </div>

            {offline.isOnline && !resend && (
              <FingerprintSection
                value={fingerprintDraft}
                onChange={setFingerprintDraft}
                subjectKind="patient"
                disabled={mutation.isPending}
              />
            )}

            <FormSection title="Identity" first>
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-[120px_minmax(0,1fr)_minmax(0,1fr)]">
                <Select label="Title" options={TITLE_OPTIONS} placeholder="Select" {...register("title")} />
                <Input
                  label="First name"
                  required
                  icon={<User className="size-4" aria-hidden />}
                  placeholder="Lindiwe"
                  autoComplete="given-name"
                  error={errors.firstName?.message}
                  {...register("firstName")}
                />
                <Input
                  label="Last name"
                  required
                  placeholder="Mokoena"
                  autoComplete="family-name"
                  error={errors.lastName?.message}
                  {...register("lastName")}
                />
              </div>

              <ChoiceChips
                label="Nationality"
                required
                options={NATIONALITY_OPTIONS}
                value={nationality}
                onChange={chooseNationality}
              />

              {southAfrican ? (
                <>
                  <Input
                    label="SA ID number"
                    required
                    icon={<CreditCard className="size-4" aria-hidden />}
                    placeholder="9005155001084"
                    inputMode="numeric"
                    autoComplete="off"
                    hint={!errors.idNumber && !idDetails ? "Date of birth, sex and citizenship are read from this." : undefined}
                    error={errors.idNumber?.message}
                    {...register("idNumber")}
                  />
                  {idDetails && !errors.idNumber && (
                    <p className="-mt-2 flex flex-wrap gap-1.5 text-[12.5px]">
                      <span className="rounded-full bg-surface-sunken px-2.5 py-0.5 text-text-secondary">
                        Born {formatIdDate(idDetails.dateOfBirth)} · {idDetails.age} years
                      </span>
                      <span className="rounded-full bg-surface-sunken px-2.5 py-0.5 text-text-secondary">
                        Sex: {idDetails.gender === "MALE" ? "male" : "female"}
                      </span>
                      <span className="rounded-full bg-brand-500/10 px-2.5 py-0.5 font-medium text-text-accent">
                        {idDetails.citizenship === "SA_CITIZEN" ? "South African citizen" : "Permanent resident"}
                      </span>
                    </p>
                  )}
                  {idTakenBy && (
                    <TakenAlert
                      what="This ID number"
                      by={idTakenBy}
                      onUseExisting={onUseExisting && (() => onUseExisting("ID_NUMBER", checkParams.idNumber))}
                    />
                  )}

                  {idDetails?.citizenship === "PERMANENT_RESIDENT" ? (
                    <Select
                      key="citizenship-resident"
                      label="Citizenship"
                      required
                      options={OTHER_COUNTRY_OPTIONS}
                      placeholder="Select the country they are a citizen of"
                      hint={!errors.citizenshipCountry ? "The ID number shows a permanent resident, so not South Africa." : undefined}
                      error={errors.citizenshipCountry?.message}
                      {...register("citizenshipCountry")}
                    />
                  ) : (
                    <Input
                      label="Citizenship"
                      required
                      icon={<Globe className="size-4" aria-hidden />}
                      readOnly
                      tabIndex={-1}
                      value={idDetails ? countryName(SOUTH_AFRICA) : ""}
                      placeholder="Filled in from the ID number"
                      hint={idDetails ? "From the ID number: a South African citizen." : undefined}
                    />
                  )}

                  <FormRow>
                    <Input
                      label="Passport number"
                      icon={<BookUser className="size-4" aria-hidden />}
                      placeholder="Optional"
                      autoComplete="off"
                      hint="If this patient also holds a passport."
                      error={errors.passportNumber?.message}
                      {...register("passportNumber")}
                    />
                    <Input
                      label="Passport expiry"
                      type="date"
                      error={errors.passportExpiry?.message}
                      {...register("passportExpiry")}
                    />
                  </FormRow>
                </>
              ) : (
                <>
                  {foreign && (
                    <>
                      <FormRow>
                        <Input
                          label="Passport number"
                          icon={<BookUser className="size-4" aria-hidden />}
                          placeholder="As on the passport"
                          autoComplete="off"
                          hint={!errors.passportNumber ? "A passport, an asylum / refugee permit, or both." : undefined}
                          error={errors.passportNumber?.message}
                          {...register("passportNumber")}
                        />
                        <Input
                          label="Passport expiry"
                          type="date"
                          error={errors.passportExpiry?.message}
                          {...register("passportExpiry")}
                        />
                      </FormRow>
                      {passportTakenBy && (
                        <TakenAlert
                          what="This passport number"
                          by={passportTakenBy}
                          onUseExisting={onUseExisting && (() => onUseExisting("PASSPORT_NUMBER", checkParams.passportNumber))}
                        />
                      )}
                      <Input
                        label="Asylum / refugee permit number"
                        icon={<FileText className="size-4" aria-hidden />}
                        placeholder="If they have one"
                        autoComplete="off"
                        error={errors.asylumNumber?.message}
                        {...register("asylumNumber")}
                      />
                      {asylumTakenBy && (
                        <TakenAlert
                          what="This permit number"
                          by={asylumTakenBy}
                          onUseExisting={onUseExisting && (() => onUseExisting("PASSPORT_NUMBER", checkParams.asylumNumber))}
                        />
                      )}
                    </>
                  )}
                  {!foreign && (
                    <p className="-mt-1 rounded-lg bg-surface-sunken px-3.5 py-2.5 text-[12.5px] text-text-secondary">
                      No ID, passport or permit: the date of birth and sex given here identify the patient, so search
                      carefully first.
                    </p>
                  )}
                  <FormRow>
                    <Input
                      label="Date of birth"
                      required
                      type="date"
                      max={new Date().toISOString().slice(0, 10)}
                      hint={!errors.dateOfBirth && typedAge !== null ? `${typedAge} years old` : undefined}
                      error={errors.dateOfBirth?.message}
                      {...register("dateOfBirth")}
                    />
                    <ChoiceChips
                      label="Sex"
                      required
                      options={SEX_OPTIONS}
                      value={watch("gender") as Gender | ""}
                      onChange={(value) => setValue("gender", value, { shouldValidate: !!errors.gender })}
                      error={errors.gender?.message}
                    />
                  </FormRow>
                  <Select
                    key={foreign ? "citizenship-foreign" : "citizenship-undocumented"}
                    label="Citizenship"
                    required
                    options={foreign ? OTHER_COUNTRY_OPTIONS : COUNTRY_OPTIONS}
                    placeholder="Select the country they are a citizen of"
                    hint={
                      !errors.citizenshipCountry
                        ? foreign
                          ? "Every country, except South Africa."
                          : "Every country, South Africa included."
                        : undefined
                    }
                    error={errors.citizenshipCountry?.message}
                    {...register("citizenshipCountry")}
                  />
                </>
              )}

              <ChoiceChips
                label="Gender"
                required
                options={GENDER_OPTIONS}
                value={genderIdentity as GenderIdentity | ""}
                onChange={(value) => {
                  genderTouched.current = true;
                  setValue("genderIdentity", value, { shouldValidate: !!errors.genderIdentity });
                }}
                hint={
                  !errors.genderIdentity
                    ? southAfrican
                      ? "Starts as the sex on the ID number; change it if the patient identifies differently."
                      : "Starts as the sex chosen above; change it if the patient identifies differently."
                    : undefined
                }
                error={errors.genderIdentity?.message}
              />

              {facilityId && (
                <Input
                  label={`File number${facilityName ? ` at ${facilityName}` : ""}`}
                  icon={<Hash className="size-4" aria-hidden />}
                  placeholder="The number on the clinic's paper file, e.g. 10234"
                  autoComplete="off"
                  hint={!errors.fileNumber && !fileTakenBy ? "Optional. Must be unique at this clinic." : undefined}
                  error={
                    errors.fileNumber?.message ??
                    (fileTakenBy
                      ? `Already used here by ${fileTakenBy.firstName} ${fileTakenBy.lastName} (${fileTakenBy.mpiNumber}).`
                      : undefined)
                  }
                  {...register("fileNumber")}
                />
              )}
            </FormSection>

            <FormSection title="Personal details" hint="Optional, but complete what the patient can tell you.">
              <FormRow>
                <Select
                  label="Marital status"
                  options={MARITAL_STATUS_OPTIONS}
                  placeholder="Select"
                  {...register("maritalStatus")}
                />
                <Select label="Home language" options={LANGUAGE_OPTIONS} placeholder="Select" {...register("homeLanguage")} />
              </FormRow>
              <FormRow>
                <Select label="Religion" options={RELIGION_OPTIONS} placeholder="Select" {...register("religion")} />
                <Select
                  label="Population group"
                  options={POPULATION_GROUP_OPTIONS}
                  placeholder="Select"
                  hint="As recorded for national health statistics."
                  {...register("populationGroup")}
                />
              </FormRow>
            </FormSection>

            <FormSection title="Contact details">
              <FormRow>
                <Input
                  label="Contact number"
                  required
                  icon={<Phone className="size-4" aria-hidden />}
                  placeholder="+27 82 123 4567"
                  autoComplete="tel"
                  error={errors.contactNumber?.message}
                  {...register("contactNumber")}
                />
                <Input
                  label="Alternative number"
                  icon={<Phone className="size-4" aria-hidden />}
                  placeholder="Optional, e.g. 0731234567"
                  autoComplete="off"
                  error={errors.alternativeContactNumber?.message}
                  {...register("alternativeContactNumber")}
                />
              </FormRow>
              {sharedNumberWith.length > 0 && (
                <p className="-mt-2 rounded-lg bg-warning-50 px-3.5 py-2 text-[12.5px] text-warning-600">
                  This number is also given by{" "}
                  {sharedNumberWith.map((p) => `${p.firstName} ${p.lastName} (${p.mpiNumber})`).join(", ")}. That's fine
                  for a shared family phone; check it isn't the same person.
                </p>
              )}
              <Input
                label="Email"
                type="email"
                icon={<Mail className="size-4" aria-hidden />}
                placeholder="Optional"
                autoComplete="email"
                hint={!errors.email ? "Used to notify this patient if their record is ever migrated to another facility." : undefined}
                error={errors.email?.message}
                {...register("email")}
              />
            </FormSection>

            <FormSection title="Home address" hint="Where the patient lives.">
              <Input
                label="Street address"
                required
                icon={<MapPin className="size-4" aria-hidden />}
                placeholder="House number and street, e.g. 12 Church Street"
                autoComplete="street-address"
                error={errors.address?.message}
                {...register("address")}
              />
              <FormRow>
                <Input
                  label="Suburb"
                  list="home-suburb-suggestions"
                  placeholder="Karenpark"
                  error={errors.suburb?.message}
                  {...register("suburb")}
                />
                <Input
                  label="City or town"
                  list="home-city-suggestions"
                  placeholder="Pretoria"
                  error={errors.city?.message}
                  {...register("city")}
                />
              </FormRow>
              <Suggestions id="home-city-suggestions" values={citySuggestions(homeProvince)} />
              <Suggestions id="home-suburb-suggestions" values={suburbSuggestions(homeCity)} />
              <FormRow>
                <Select label="Province" options={PROVINCE_OPTIONS} placeholder="Select" {...register("province")} />
                <Input
                  label="Postal code"
                  inputMode="numeric"
                  placeholder="0118"
                  error={errors.postalCode?.message}
                  {...register("postalCode")}
                />
              </FormRow>
              <FormRow>
                <Input label="Ward" placeholder="e.g. Ward 2" error={errors.ward?.message} {...register("ward")} />
              </FormRow>
            </FormSection>

            <FormSection title="Employment">
              <ChoiceChips
                label="Is the patient employed?"
                options={YES_NO}
                value={employed === null ? "" : employed ? "YES" : "NO"}
                onChange={(answer) => answerEmployed(answer === "YES")}
              />
              {employed === true && (
                <div className="flex flex-col gap-4 rounded-xl border border-border-subtle bg-surface-sunken/40 p-4">
                  <ChoiceChips
                    label="Type of work"
                    size="sm"
                    options={EMPLOYED_OPTIONS}
                    value={employmentStatus as EmploymentStatus}
                    onChange={(status) => setValue("employmentStatus", status)}
                  />
                  <FormRow>
                    <Input
                      label="Occupation"
                      placeholder="e.g. Teacher"
                      error={errors.occupation?.message}
                      {...register("occupation")}
                    />
                    <Input
                      label={employmentStatus === "SELF_EMPLOYED" ? "Business name" : "Employer"}
                      placeholder={employmentStatus === "SELF_EMPLOYED" ? "e.g. Dube Spaza Shop" : "Company or employer name"}
                      error={errors.employerName?.message}
                      {...register("employerName")}
                    />
                  </FormRow>
                  <FormRow>
                    <Input
                      label="Work number"
                      icon={<Phone className="size-4" aria-hidden />}
                      placeholder="e.g. 0121234567"
                      error={errors.workContactNumber?.message}
                      {...register("workContactNumber")}
                    />
                    <Input
                      label="Work email"
                      type="email"
                      icon={<Mail className="size-4" aria-hidden />}
                      placeholder="Optional"
                      error={errors.employerEmail?.message}
                      {...register("employerEmail")}
                    />
                  </FormRow>

                  <fieldset className="flex flex-col gap-4 border-t border-border-subtle pt-4">
                    <legend className="float-left mb-1 flex items-center gap-1.5 text-[13.5px] font-semibold text-text-primary">
                      <Building2 className="size-4 text-text-secondary" aria-hidden />
                      Workplace address
                    </legend>
                    <FormRow>
                      <Select
                        label="Country"
                        options={COUNTRY_OPTIONS}
                        value={employerCountry}
                        onChange={(e) => chooseEmployerCountry(e.target.value)}
                      />
                      {employerInSouthAfrica ? (
                        <Select
                          label="Province"
                          options={SA_PROVINCE_NAME_OPTIONS}
                          placeholder="Select"
                          {...register("employerProvince")}
                        />
                      ) : (
                        <Input
                          label="Province or state"
                          placeholder="Optional"
                          error={errors.employerProvince?.message}
                          {...register("employerProvince")}
                        />
                      )}
                    </FormRow>
                    <FormRow>
                      <Input
                        label="City or town"
                        list={employerInSouthAfrica ? "employer-city-suggestions" : undefined}
                        placeholder={employerInSouthAfrica ? "e.g. Pretoria" : "Optional"}
                        error={errors.employerCity?.message}
                        {...register("employerCity")}
                      />
                      <Input
                        label="Suburb or region"
                        list={employerInSouthAfrica ? "employer-suburb-suggestions" : undefined}
                        placeholder={employerInSouthAfrica ? "e.g. Pretoria CBD" : "Optional"}
                        error={errors.employerSuburb?.message}
                        {...register("employerSuburb")}
                      />
                    </FormRow>
                    <Input
                      label="Street address"
                      icon={<MapPin className="size-4" aria-hidden />}
                      placeholder="e.g. 1 Church Street"
                      error={errors.workAddress?.message}
                      {...register("workAddress")}
                    />
                    <FormRow>
                      <Input
                        label="Area code"
                        inputMode={employerInSouthAfrica ? "numeric" : undefined}
                        placeholder={employerInSouthAfrica ? "e.g. 0002" : "Postal or ZIP code"}
                        error={errors.employerPostalCode?.message}
                        {...register("employerPostalCode")}
                      />
                    </FormRow>
                    {employerInSouthAfrica && (
                      <>
                        <Suggestions id="employer-city-suggestions" values={citySuggestions(employerProvinceCode)} />
                        <Suggestions id="employer-suburb-suggestions" values={suburbSuggestions(employerCity)} />
                      </>
                    )}
                  </fieldset>
                </div>
              )}
              {employed === false && (
                <ChoiceChips
                  label="Which describes them best?"
                  size="sm"
                  options={NOT_EMPLOYED_OPTIONS}
                  value={employmentStatus as EmploymentStatus}
                  onChange={(status) => setValue("employmentStatus", status)}
                />
              )}
            </FormSection>

            <FormSection title="Medical aid">
              <ChoiceChips
                label="Does the patient have medical aid?"
                options={YES_NO}
                value={hasMedicalAid}
                onChange={answerMedicalAid}
              />
              {hasMedicalAid === "YES" && (
                <div className="flex flex-col gap-4 rounded-xl border border-border-subtle bg-surface-sunken/40 p-4">
                  <FormRow>
                    <Input
                      label="Medical aid provider"
                      required
                      icon={<HeartPulse className="size-4" aria-hidden />}
                      list="medical-aid-suggestions"
                      placeholder="e.g. GEMS, Bonitas, Discovery"
                      error={errors.medicalAidProvider?.message}
                      {...register("medicalAidProvider")}
                    />
                    <Input
                      label="Medical aid number"
                      icon={<Hash className="size-4" aria-hidden />}
                      placeholder="The member number on their card"
                      error={errors.medicalAidNumber?.message}
                      {...register("medicalAidNumber")}
                    />
                  </FormRow>
                  <Suggestions id="medical-aid-suggestions" values={medicalAidNames} />
                </div>
              )}
            </FormSection>

            <FormSection title="Next of kin" hint="Someone to contact about the patient. More can be added from the record.">
              <FormRow>
                <Input label="First name" placeholder="Sipho" error={errors.nokFirstName?.message} {...register("nokFirstName")} />
                <Input label="Surname" placeholder="Dube" error={errors.nokLastName?.message} {...register("nokLastName")} />
              </FormRow>
              <FormRow>
                <Select
                  label="Relationship"
                  options={NEXT_OF_KIN_RELATIONSHIP_OPTIONS}
                  placeholder="Select"
                  error={errors.nokRelationship?.message}
                  {...register("nokRelationship")}
                />
                <Input
                  label="Contact number"
                  icon={<Phone className="size-4" aria-hidden />}
                  placeholder="0831234567"
                  error={errors.nokContactNumber?.message}
                  {...register("nokContactNumber")}
                />
              </FormRow>
            </FormSection>

            <FormSection title="Dependants" hint="People who depend on the patient, e.g. children on their medical aid.">
              <ChoiceChips
                label="Does the patient have any dependants?"
                options={YES_NO}
                value={hasDependants}
                onChange={answerDependants}
              />
              {hasDependants === "YES" && (
                <div className="flex flex-col gap-3">
                  {dependantRows.fields.map((field, index) => {
                    const row = dependantValues?.[index];
                    const fromId = row ? parseSaIdNumber(row.idNumber.trim()) : null;
                    const rowErrors = errors.dependants?.[index];
                    return (
                      <div
                        key={field.id}
                        className="flex flex-col gap-4 rounded-xl border border-border-subtle bg-surface-sunken/40 p-4"
                      >
                        <div className="flex items-center justify-between">
                          <span className="text-[13px] font-semibold text-text-primary">Dependant {index + 1}</span>
                          {dependantRows.fields.length > 1 && (
                            <button
                              type="button"
                              onClick={() => dependantRows.remove(index)}
                              aria-label={`Remove dependant ${index + 1}`}
                              className="text-text-secondary transition-colors duration-150 hover:text-critical-600"
                            >
                              <X className="size-4" aria-hidden />
                            </button>
                          )}
                        </div>
                        <FormRow>
                          <Input
                            label="First name"
                            required
                            error={rowErrors?.firstName?.message}
                            {...register(`dependants.${index}.firstName`)}
                          />
                          <Input
                            label="Surname"
                            required
                            error={rowErrors?.lastName?.message}
                            {...register(`dependants.${index}.lastName`)}
                          />
                        </FormRow>
                        <FormRow>
                          <Input
                            label="ID number"
                            inputMode="numeric"
                            placeholder="Optional"
                            error={rowErrors?.idNumber?.message}
                            {...register(`dependants.${index}.idNumber`)}
                          />
                          {fromId ? (
                            <Input
                              key="age-from-id"
                              label="Age"
                              readOnly
                              tabIndex={-1}
                              value={String(fromId.age)}
                              hint="From the ID number."
                            />
                          ) : (
                            <Input
                              key="age-typed"
                              label="Age"
                              inputMode="numeric"
                              placeholder="Years, if there's no ID number"
                              error={rowErrors?.age?.message}
                              {...register(`dependants.${index}.age`)}
                            />
                          )}
                        </FormRow>
                        <FormRow>
                          <Select
                            label="Relationship"
                            required
                            options={DEPENDANT_RELATIONSHIP_OPTIONS}
                            placeholder="Select"
                            error={rowErrors?.relationship?.message}
                            {...register(`dependants.${index}.relationship`)}
                          />
                          <Input
                            label="Dependant code"
                            inputMode="numeric"
                            placeholder="e.g. 01"
                            hint={!rowErrors?.dependantCode ? "Their code on the patient's medical aid, if any." : undefined}
                            error={rowErrors?.dependantCode?.message}
                            {...register(`dependants.${index}.dependantCode`)}
                          />
                        </FormRow>
                        {row?.relationship === "OTHER" && (
                          <Input
                            label="How are they related?"
                            required
                            placeholder="e.g. Godchild"
                            error={rowErrors?.relationshipOther?.message}
                            {...register(`dependants.${index}.relationshipOther`)}
                          />
                        )}
                      </div>
                    );
                  })}
                  {dependantRows.fields.length < MAX_DEPENDANTS && (
                    <button
                      type="button"
                      onClick={() => dependantRows.append(EMPTY_DEPENDANT)}
                      className="inline-flex w-fit items-center gap-1.5 text-[13px] font-medium text-text-accent hover:underline"
                    >
                      <Plus className="size-3.5" aria-hidden />
                      Add another dependant
                    </button>
                  )}
                </div>
              )}
            </FormSection>

            <FormSection title="Guardian">
              <div className="flex items-center justify-between gap-3 rounded-lg border border-border-strong px-3.5 py-3">
                <div className="flex items-center gap-2">
                  <Users className="size-4 text-text-secondary" aria-hidden />
                  <div>
                    <p className="text-[13.5px] font-medium text-text-primary">Travelling with a guardian?</p>
                    <p className="text-[12.5px] text-text-secondary">
                      For a minor, or anyone who may need to be reached on the patient's behalf.
                    </p>
                  </div>
                </div>
                <Switch checked={guardiansEnabled} onChange={toggleGuardians} label="Travelling with a guardian" />
              </div>

              {guardiansEnabled && (
                <div className="flex flex-col gap-3">
                  {guardians.map((guardian, index) => (
                    <GuardianEntry
                      key={guardian.key}
                      index={index}
                      guardian={guardian}
                      onUpdate={(patch) => updateGuardian(guardian.key, patch)}
                      onRemove={() => setGuardians((list) => list.filter((g) => g.key !== guardian.key))}
                      canRemove={guardians.length > 1}
                    />
                  ))}
                  {guardians.length < MAX_GUARDIANS && (
                    <button
                      type="button"
                      onClick={() => setGuardians((list) => [...list, emptyGuardian()])}
                      className="inline-flex w-fit items-center gap-1.5 text-[13px] font-medium text-text-accent hover:underline"
                    >
                      <Plus className="size-3.5" aria-hidden />
                      Add another guardian
                    </button>
                  )}
                </div>
              )}
            </FormSection>

            <FormSection title="Documents" hint="Optional — attach a scan or photo now, or add these later from the patient's record.">
              <FormRow>
                <DocumentPickerField label="ID copy" icon={CreditCard} file={idCopyFile} onChange={setIdCopyFile} />
                <DocumentPickerField
                  label="Birth certificate"
                  icon={Baby}
                  file={birthCertificateFile}
                  onChange={setBirthCertificateFile}
                />
                {hasMedicalAid === "YES" && (
                  <DocumentPickerField
                    label="Medical aid card"
                    icon={HeartPulse}
                    file={medicalAidCardFile}
                    onChange={setMedicalAidCardFile}
                  />
                )}
              </FormRow>
            </FormSection>

            <Button type="submit" size="lg" loading={isSubmitting || mutation.isPending} className="mt-1 w-full">
              Register patient
            </Button>
          </form>
        </Card>
      )}
    </div>
  );
}