import { useState, type ReactNode } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { ClipboardList, Pencil, Plus, Trash2 } from "lucide-react";
import {
  addNextOfKin,
  removeNextOfKin,
  updatePatientProfile,
  type EmploymentStatus,
  type NextOfKinInput,
  type NextOfKinRelationship,
  type PatientProfileDetails,
} from "@/shared/api/patientRegistration";
import type { Patient } from "@/shared/api/patients";
import { ApiError } from "@/shared/api/client";
import { Card } from "@/shared/components/Card";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import { FormRow } from "@/shared/components/FormRow";
import { ChoiceChips } from "@/shared/components/ChoiceChips";
import {
  COUNTRY_OPTIONS,
  EMPLOYED_OPTIONS,
  EMPLOYMENT_STATUS_OPTIONS,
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
  GENDER_OPTIONS,
  isEmployed,
  optionLabel,
} from "@/shared/lib/patientOptions";
import { citySuggestions, suburbSuggestions } from "@/shared/lib/saPlaces";
import { profileQueryKey, usePatientProfile, workplaceAddress } from "./patientProfileView";
import { DependantsList } from "./DependantsList";
import { PatientClinicsList } from "./PatientClinicsList";

const MAX_NEXT_OF_KIN = 3;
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
const YES_NO = [
  { value: "YES" as const, label: "Yes" },
  { value: "NO" as const, label: "No" },
];

type Draft = Record<keyof PatientProfileDetails, string>;
const FIELDS: Array<keyof PatientProfileDetails> = [
  "title",
  "maritalStatus",
  "homeLanguage",
  "religion",
  "populationGroup",
  "citizenshipCountry",
  "alternativeContactNumber",
  "suburb",
  "city",
  "province",
  "postalCode",
  "ward",
  "employmentStatus",
  "employerName",
  "occupation",
  "workContactNumber",
  "workAddress",
  "employerEmail",
  "employerCountry",
  "employerProvince",
  "employerCity",
  "employerSuburb",
  "employerPostalCode",
  "genderIdentity",
  "hprsNumber",
];

function toDraft(details: PatientProfileDetails): Draft {
  return Object.fromEntries(FIELDS.map((field) => [field, (details[field] as string | null | undefined) ?? ""])) as Draft;
}

function fromDraft(draft: Draft): PatientProfileDetails {
  const details = Object.fromEntries(FIELDS.map((field) => [field, draft[field].trim() || null])) as PatientProfileDetails;
  if (!isEmployed(details.employmentStatus)) {
    for (const field of EMPLOYER_FIELDS) details[field] = null;
  }
  return details;
}

// A labelled group of details on the record (Personal details, Employment).
function DetailGroup({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section>
      <h3 className="mb-2.5 text-[13.5px] font-semibold text-text-primary">{title}</h3>
      <dl className="grid grid-cols-1 gap-x-6 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">{children}</dl>
    </section>
  );
}

function Detail({ label, value, wide }: { label: string; value: string | null | undefined; wide?: boolean }) {
  return (
    <div className={wide ? "sm:col-span-2" : undefined}>
      <dt className="text-[11px] font-medium uppercase tracking-wide text-text-secondary">{label}</dt>
      <dd className="mt-0.5 text-[13.5px] text-text-primary">{value || <span className="text-text-secondary">—</span>}</dd>
    </div>
  );
}

// A titled part of the "Update details" form.
function EditSection({ title, hint, children }: { title: string; hint?: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-4 border-t border-border-subtle pt-4 first:border-t-0 first:pt-0">
      <div>
        <h3 className="text-[13.5px] font-semibold text-text-primary">{title}</h3>
        {hint && <p className="mt-0.5 text-[12.5px] text-text-secondary">{hint}</p>}
      </div>
      {children}
    </section>
  );
}

// Patient Registration's details beyond the core record: personal details and
// employment (shown here), citizenship, alternative number and the rest of the
// home address (shown with the Demographics, edited here), clinic file numbers
// and next of kin.
export function RegistrationDetailsCard({ patient }: { patient: Patient }) {
  const queryClient = useQueryClient();
  const profileQuery = usePatientProfile(patient.id);
  const refresh = () => queryClient.invalidateQueries({ queryKey: profileQueryKey(patient.id) });
  const archived = patient.archived;
  // An SA citizen's citizenship is South Africa (from the ID number); anyone
  // else chooses theirs: never South Africa for a permanent resident or a
  // Non-South African, any country for a Non-Documented patient.
  const saCitizen = patient.citizenshipStatus === "SA_CITIZEN";
  const citizenshipOptions = patient.citizenshipStatus === "UNDOCUMENTED" ? COUNTRY_OPTIONS : OTHER_COUNTRY_OPTIONS;
  const citizenshipHint =
    patient.citizenshipStatus === "PERMANENT_RESIDENT"
      ? "The ID number shows a permanent resident, so not South Africa."
      : patient.citizenshipStatus === "FOREIGN_NATIONAL"
        ? "A Non-South African patient."
        : "A Non-Documented patient: any country, South Africa included.";

  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState<Draft | null>(null);
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: () => {
      const details = fromDraft(draft as Draft);
      if (saCitizen) details.citizenshipCountry = SOUTH_AFRICA;
      return updatePatientProfile(patient.id, details, reason.trim() || undefined);
    },
    onSuccess: () => {
      setEditing(false);
      setReason("");
      refresh();
      queryClient.invalidateQueries({ queryKey: ["patients", patient.id, "history"] });
    },
    onError: (e) => setError(e instanceof ApiError ? e.message : "Couldn't save the details. Try again."),
  });

  const profile = profileQuery.data;
  const details = profile?.profile ?? {};
  const set = (field: keyof PatientProfileDetails) => (value: string) =>
    setDraft((current) => ({ ...(current as Draft), [field]: value }));
  const draftEmployed = draft?.employmentStatus ? isEmployed(draft.employmentStatus) : null;
  const answerEmployed = (yes: boolean) => {
    if (yes === draftEmployed) return;
    setDraft((current) => {
      const next = { ...(current as Draft), employmentStatus: yes ? "EMPLOYED" : "UNEMPLOYED" };
      for (const field of EMPLOYER_FIELDS) next[field] = "";
      if (yes) next.employerCountry = SOUTH_AFRICA;
      return next;
    });
  };
  const draftInSouthAfrica = draft?.employerCountry === SOUTH_AFRICA;
  const chooseEmployerCountry = (code: string) =>
    setDraft((current) => {
      const next = { ...(current as Draft), employerCountry: code };
      if ((code === SOUTH_AFRICA) !== draftInSouthAfrica) next.employerProvince = "";
      return next;
    });
  const draftProvinceCode = PROVINCE_OPTIONS.find((p) => p.label === draft?.employerProvince)?.value;

  const employed = details.employmentStatus ? isEmployed(details.employmentStatus) : null;

  return (
    <Card className="mt-6 p-6">
      <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <ClipboardList className="size-4 text-text-secondary" aria-hidden />
          <div>
            <h2 className="text-[14.5px] font-semibold text-text-primary">Registration details</h2>
            <p className="text-[12.5px] text-text-secondary">
              Personal details, employment, clinics and file numbers, next of kin and dependants.
            </p>
          </div>
        </div>
        {!archived && !editing && profile && (
          <Button
            variant="secondary"
            size="md"
            icon={<Pencil className="size-3.5" aria-hidden />}
            onClick={() => {
              setDraft(toDraft(profile.profile));
              setError(null);
              setEditing(true);
            }}
          >
            Update details
          </Button>
        )}
      </div>

      {profileQuery.isLoading ? (
        <p className="text-[13.5px] text-text-secondary">Loading…</p>
      ) : profileQuery.isError ? (
        <p className="text-[13.5px] text-critical-600">Couldn't load the registration details.</p>
      ) : editing && draft ? (
        <div className="flex flex-col gap-5">
          <EditSection title="Citizenship">
            {saCitizen ? (
              <p className="text-[13.5px] text-text-primary">
                South Africa <span className="text-text-secondary">— from the ID number (a South African citizen).</span>
              </p>
            ) : (
              <Select
                label="Citizenship"
                required
                options={citizenshipOptions}
                placeholder="Select the country they are a citizen of"
                hint={citizenshipHint}
                value={draft.citizenshipCountry}
                onChange={(e) => set("citizenshipCountry")(e.target.value)}
              />
            )}
          </EditSection>

          <EditSection title="Personal details">
            <FormRow>
              <Select
                label="Gender"
                options={GENDER_OPTIONS}
                placeholder="Select"
                hint="Their sex (from the ID number or as registered) stays as it is."
                value={draft.genderIdentity}
                onChange={(e) => set("genderIdentity")(e.target.value)}
              />
              <Input
                label="HPRS number"
                maxLength={20}
                hint="Health Patient Registration System number, if they have one."
                value={draft.hprsNumber}
                onChange={(e) => set("hprsNumber")(e.target.value.toUpperCase())}
              />
            </FormRow>
            <FormRow>
              <Select label="Title" options={TITLE_OPTIONS} placeholder="Select" value={draft.title} onChange={(e) => set("title")(e.target.value)} />
              <Select label="Marital status" options={MARITAL_STATUS_OPTIONS} placeholder="Select" value={draft.maritalStatus} onChange={(e) => set("maritalStatus")(e.target.value)} />
            </FormRow>
            <FormRow>
              <Select label="Home language" options={LANGUAGE_OPTIONS} placeholder="Select" value={draft.homeLanguage} onChange={(e) => set("homeLanguage")(e.target.value)} />
              <Select label="Religion" options={RELIGION_OPTIONS} placeholder="Select" value={draft.religion} onChange={(e) => set("religion")(e.target.value)} />
            </FormRow>
            <FormRow>
              <Select label="Population group" options={POPULATION_GROUP_OPTIONS} placeholder="Select" value={draft.populationGroup} onChange={(e) => set("populationGroup")(e.target.value)} />
            </FormRow>
          </EditSection>

          <EditSection title="Contact details">
            <FormRow>
              <Input label="Alternative number" value={draft.alternativeContactNumber} onChange={(e) => set("alternativeContactNumber")(e.target.value)} />
            </FormRow>
          </EditSection>

          <EditSection title="Home address" hint="The street address is changed under Demographics.">
            <p className="text-[13.5px] text-text-primary">
              <span className="text-text-secondary">Street address: </span>
              {patient.address}
            </p>
            <FormRow>
              <Input label="Suburb" value={draft.suburb} onChange={(e) => set("suburb")(e.target.value)} />
              <Input label="City or town" value={draft.city} onChange={(e) => set("city")(e.target.value)} />
            </FormRow>
            <FormRow>
              <Select label="Province" options={PROVINCE_OPTIONS} placeholder="Select" value={draft.province} onChange={(e) => set("province")(e.target.value)} />
              <Input label="Postal code" inputMode="numeric" value={draft.postalCode} onChange={(e) => set("postalCode")(e.target.value)} />
            </FormRow>
            <FormRow>
              <Input label="Ward" value={draft.ward} onChange={(e) => set("ward")(e.target.value)} />
            </FormRow>
          </EditSection>

          <EditSection title="Employment">
            <ChoiceChips
              label="Is the patient employed?"
              options={YES_NO}
              value={draftEmployed === null ? "" : draftEmployed ? "YES" : "NO"}
              onChange={(answer) => answerEmployed(answer === "YES")}
            />
            {draftEmployed === true && (
              <div className="flex flex-col gap-4 rounded-xl border border-border-subtle bg-surface-sunken/40 p-4">
                <ChoiceChips
                  label="Type of work"
                  size="sm"
                  options={EMPLOYED_OPTIONS}
                  value={draft.employmentStatus as EmploymentStatus}
                  onChange={set("employmentStatus")}
                />
                <FormRow>
                  <Input label="Occupation" value={draft.occupation} onChange={(e) => set("occupation")(e.target.value)} />
                  <Input
                    label={draft.employmentStatus === "SELF_EMPLOYED" ? "Business name" : "Employer"}
                    value={draft.employerName}
                    onChange={(e) => set("employerName")(e.target.value)}
                  />
                </FormRow>
                <FormRow>
                  <Input label="Work number" value={draft.workContactNumber} onChange={(e) => set("workContactNumber")(e.target.value)} />
                  <Input label="Work email" type="email" value={draft.employerEmail} onChange={(e) => set("employerEmail")(e.target.value)} />
                </FormRow>
                <fieldset className="flex flex-col gap-4 border-t border-border-subtle pt-4">
                  <legend className="float-left mb-1 text-[13.5px] font-semibold text-text-primary">Workplace address</legend>
                  <FormRow>
                    <Select
                      label="Country"
                      options={COUNTRY_OPTIONS}
                      value={draft.employerCountry}
                      onChange={(e) => chooseEmployerCountry(e.target.value)}
                    />
                    {draftInSouthAfrica ? (
                      <Select
                        label="Province"
                        options={SA_PROVINCE_NAME_OPTIONS}
                        placeholder="Select"
                        value={draft.employerProvince}
                        onChange={(e) => set("employerProvince")(e.target.value)}
                      />
                    ) : (
                      <Input label="Province or state" value={draft.employerProvince} onChange={(e) => set("employerProvince")(e.target.value)} />
                    )}
                  </FormRow>
                  <FormRow>
                    <Input
                      label="City or town"
                      list={draftInSouthAfrica ? "record-employer-cities" : undefined}
                      value={draft.employerCity}
                      onChange={(e) => set("employerCity")(e.target.value)}
                    />
                    <Input
                      label="Suburb or region"
                      list={draftInSouthAfrica ? "record-employer-suburbs" : undefined}
                      value={draft.employerSuburb}
                      onChange={(e) => set("employerSuburb")(e.target.value)}
                    />
                  </FormRow>
                  <Input label="Street address" value={draft.workAddress} onChange={(e) => set("workAddress")(e.target.value)} />
                  <FormRow>
                    <Input label="Area code" value={draft.employerPostalCode} onChange={(e) => set("employerPostalCode")(e.target.value)} />
                  </FormRow>
                  {draftInSouthAfrica && (
                    <>
                      <datalist id="record-employer-cities">
                        {citySuggestions(draftProvinceCode).map((city) => (
                          <option key={city} value={city} />
                        ))}
                      </datalist>
                      <datalist id="record-employer-suburbs">
                        {suburbSuggestions(draft.employerCity).map((suburb) => (
                          <option key={suburb} value={suburb} />
                        ))}
                      </datalist>
                    </>
                  )}
                </fieldset>
              </div>
            )}
            {draftEmployed === false && (
              <ChoiceChips
                label="Which describes them best?"
                size="sm"
                options={NOT_EMPLOYED_OPTIONS}
                value={draft.employmentStatus as EmploymentStatus}
                onChange={set("employmentStatus")}
              />
            )}
          </EditSection>

          <section className="flex flex-col gap-4 border-t border-border-subtle pt-4">
            <Input
              label="Reason for the change"
              placeholder="e.g. Patient moved house"
              hint="Kept in the record's change history."
              value={reason}
              onChange={(e) => setReason(e.target.value)}
            />
            {error && (
              <p role="alert" className="text-[13.5px] text-critical-600">
                {error}
              </p>
            )}
            <div className="flex justify-end gap-2">
              <Button variant="secondary" size="md" onClick={() => setEditing(false)}>
                Cancel
              </Button>
              <Button
                size="md"
                loading={save.isPending}
                disabled={!saCitizen && !draft.citizenshipCountry}
                onClick={() => save.mutate()}
              >
                Save details
              </Button>
            </div>
          </section>
        </div>
      ) : (
        <div className="flex flex-col gap-5">
          <DetailGroup title="Personal details">
            <Detail label="Title" value={optionLabel(TITLE_OPTIONS, details.title)} />
            <Detail label="Marital status" value={optionLabel(MARITAL_STATUS_OPTIONS, details.maritalStatus)} />
            <Detail label="Home language" value={details.homeLanguage} />
            <Detail label="Religion" value={details.religion} />
            <Detail label="Population group" value={optionLabel(POPULATION_GROUP_OPTIONS, details.populationGroup)} />
            <Detail label="HPRS number" value={details.hprsNumber} />
          </DetailGroup>
          <div className="border-t border-border-subtle pt-4">
            <DetailGroup title="Employment">
              <Detail label="Employed" value={employed === null ? null : employed ? "Yes" : "No"} />
              {employed !== null && (
                <Detail
                  label={employed ? "Type of work" : "Status"}
                  value={optionLabel(EMPLOYMENT_STATUS_OPTIONS, details.employmentStatus)}
                />
              )}
              {employed && (
                <>
                  <Detail label="Occupation" value={details.occupation} />
                  <Detail
                    label={details.employmentStatus === "SELF_EMPLOYED" ? "Business name" : "Employer"}
                    value={details.employerName}
                  />
                  <Detail label="Work number" value={details.workContactNumber} />
                  <Detail label="Work email" value={details.employerEmail} />
                  <Detail label="Workplace address" value={workplaceAddress(details)} wide />
                </>
              )}
            </DetailGroup>
          </div>
        </div>
      )}

      {profile && (
        <>
          <PatientClinicsList patientId={patient.id} archived={archived} />
          <NextOfKinList patientId={patient.id} archived={archived} nextOfKin={profile.nextOfKin} onChanged={refresh} />
          <DependantsList patientId={patient.id} archived={archived} />
        </>
      )}
    </Card>
  );
}

const EMPTY_KIN: NextOfKinInput = { firstName: "", lastName: "", relationship: "" as NextOfKinRelationship, contactNumber: "" };

function NextOfKinList({
  patientId,
  archived,
  nextOfKin,
  onChanged,
}: {
  patientId: string;
  archived: boolean;
  nextOfKin: Array<{ id: string; firstName: string; lastName: string; relationship: NextOfKinRelationship; contactNumber: string; address: string | null }>;
  onChanged: () => void;
}) {
  const [adding, setAdding] = useState(false);
  const [draft, setDraft] = useState<NextOfKinInput>(EMPTY_KIN);
  const add = useMutation({
    mutationFn: () => addNextOfKin(patientId, { ...draft, address: draft.address?.trim() || undefined }),
    onSuccess: () => {
      setAdding(false);
      setDraft(EMPTY_KIN);
      onChanged();
    },
  });
  const remove = useMutation({
    mutationFn: (id: string) => removeNextOfKin(patientId, id),
    onSuccess: onChanged,
  });
  const complete = draft.firstName.trim() && draft.lastName.trim() && draft.relationship && draft.contactNumber.trim();
  return (
    <section className="mt-5 border-t border-border-subtle pt-4">
      <div className="mb-2 flex items-center justify-between gap-3">
        <h3 className="text-[13.5px] font-semibold text-text-primary">Next of kin</h3>
        {!archived && !adding && nextOfKin.length < MAX_NEXT_OF_KIN && (
          <button
            type="button"
            onClick={() => setAdding(true)}
            className="inline-flex items-center gap-1.5 text-[13px] font-medium text-text-accent hover:underline"
          >
            <Plus className="size-3.5" aria-hidden />
            Add next of kin
          </button>
        )}
      </div>
      {nextOfKin.length === 0 ? (
        <p className="text-[13px] text-text-secondary">No next of kin recorded.</p>
      ) : (
        <ul className="divide-y divide-border-subtle rounded-lg border border-border-subtle">
          {nextOfKin.map((kin) => (
            <li key={kin.id} className="flex items-center justify-between gap-3 px-3.5 py-2.5">
              <div>
                <p className="text-[13.5px] font-medium text-text-primary">
                  {kin.firstName} {kin.lastName}{" "}
                  <span className="font-normal text-text-secondary">
                    · {optionLabel(NEXT_OF_KIN_RELATIONSHIP_OPTIONS, kin.relationship)}
                  </span>
                </p>
                <p className="text-[12.5px] text-text-secondary">
                  {kin.contactNumber}
                  {kin.address ? ` · ${kin.address}` : ""}
                </p>
              </div>
              {!archived && (
                <button
                  type="button"
                  aria-label={`Remove ${kin.firstName} ${kin.lastName}`}
                  onClick={() => remove.mutate(kin.id)}
                  className="rounded-md p-1.5 text-text-secondary hover:bg-surface-sunken hover:text-critical-600"
                >
                  <Trash2 className="size-4" aria-hidden />
                </button>
              )}
            </li>
          ))}
        </ul>
      )}
      {adding && (
        <div className="mt-3 flex flex-col gap-3 rounded-lg border border-border-subtle p-3">
          <FormRow>
            <Input label="First name" required value={draft.firstName} onChange={(e) => setDraft({ ...draft, firstName: e.target.value })} />
            <Input label="Surname" required value={draft.lastName} onChange={(e) => setDraft({ ...draft, lastName: e.target.value })} />
          </FormRow>
          <FormRow>
            <Select
              label="Relationship"
              required
              options={NEXT_OF_KIN_RELATIONSHIP_OPTIONS}
              placeholder="Select"
              value={draft.relationship}
              onChange={(e) => setDraft({ ...draft, relationship: e.target.value as NextOfKinRelationship })}
            />
            <Input label="Contact number" required value={draft.contactNumber} onChange={(e) => setDraft({ ...draft, contactNumber: e.target.value })} />
          </FormRow>
          <Input label="Address" value={draft.address ?? ""} onChange={(e) => setDraft({ ...draft, address: e.target.value })} />
          {add.isError && (
            <p className="text-[13px] text-critical-600">
              {add.error instanceof ApiError ? add.error.message : "Couldn't add the next of kin."}
            </p>
          )}
          <div className="flex justify-end gap-2">
            <Button variant="secondary" size="md" onClick={() => setAdding(false)}>
              Cancel
            </Button>
            <Button size="md" loading={add.isPending} disabled={!complete} onClick={() => add.mutate()}>
              Add next of kin
            </Button>
          </div>
        </div>
      )}
      {remove.isError && (
        <p className="mt-2 text-[13px] text-critical-600">
          {remove.error instanceof ApiError ? remove.error.message : "Couldn't remove that next of kin."}
        </p>
      )}
    </section>
  );
}
