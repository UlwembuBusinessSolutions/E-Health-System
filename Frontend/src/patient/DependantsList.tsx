import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Plus, Trash2 } from "lucide-react";
import {
  addDependant,
  listDependants,
  removeDependant,
  type DependantInput,
  type DependantRelationship,
} from "@/shared/api/patientRegistration";
import { ApiError } from "@/shared/api/client";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import { FormRow } from "@/shared/components/FormRow";
import { DEPENDANT_RELATIONSHIP_OPTIONS, optionLabel } from "@/shared/lib/patientOptions";
import { parseSaIdNumber } from "@/shared/lib/queueStreams";

const MAX_DEPENDANTS = 10;
const EMPTY = { firstName: "", lastName: "", idNumber: "", age: "", relationship: "", relationshipOther: "", dependantCode: "" };

// The patient record's dependants (Registration details card): who depends on
// the patient, with age, relationship and medical aid dependant code. Added
// and removed as a whole, like next of kin.
export function DependantsList({ patientId, archived }: { patientId: string; archived: boolean }) {
  const queryClient = useQueryClient();
  const queryKey = ["patients", patientId, "dependants"];
  const dependantsQuery = useQuery({ queryKey, queryFn: () => listDependants(patientId) });
  const dependants = dependantsQuery.data ?? [];
  const refresh = () => queryClient.invalidateQueries({ queryKey });

  const [adding, setAdding] = useState(false);
  const [draft, setDraft] = useState(EMPTY);
  const fromId = parseSaIdNumber(draft.idNumber.trim());
  const add = useMutation({
    mutationFn: () => {
      const idNumber = draft.idNumber.trim();
      const input: DependantInput = {
        firstName: draft.firstName.trim(),
        lastName: draft.lastName.trim(),
        idNumber: idNumber || undefined,
        ageYears: !idNumber && draft.age.trim() ? Number(draft.age) : undefined,
        relationship: draft.relationship as DependantRelationship,
        relationshipOther: draft.relationship === "OTHER" ? draft.relationshipOther.trim() : undefined,
        dependantCode: draft.dependantCode.trim() || undefined,
      };
      return addDependant(patientId, input);
    },
    onSuccess: () => {
      setAdding(false);
      setDraft(EMPTY);
      refresh();
    },
  });
  const remove = useMutation({ mutationFn: (id: string) => removeDependant(patientId, id), onSuccess: refresh });
  const set = (field: keyof typeof EMPTY) => (value: string) => setDraft((d) => ({ ...d, [field]: value }));
  const complete =
    draft.firstName.trim() &&
    draft.lastName.trim() &&
    draft.relationship &&
    (draft.relationship !== "OTHER" || draft.relationshipOther.trim());

  return (
    <section className="mt-5 border-t border-border-subtle pt-4">
      <div className="mb-2 flex items-center justify-between gap-3">
        <h3 className="text-[13.5px] font-semibold text-text-primary">Dependants</h3>
        {!archived && !adding && dependants.length < MAX_DEPENDANTS && (
          <button
            type="button"
            onClick={() => setAdding(true)}
            className="inline-flex items-center gap-1.5 text-[13px] font-medium text-text-accent hover:underline"
          >
            <Plus className="size-3.5" aria-hidden />
            Add dependant
          </button>
        )}
      </div>
      {dependantsQuery.isLoading ? (
        <p className="text-[13px] text-text-secondary">Loading…</p>
      ) : dependants.length === 0 ? (
        <p className="text-[13px] text-text-secondary">No dependants recorded.</p>
      ) : (
        <ul className="divide-y divide-border-subtle rounded-lg border border-border-subtle">
          {dependants.map((d) => (
            <li key={d.id} className="flex items-center justify-between gap-3 px-3.5 py-2.5">
              <div>
                <p className="text-[13.5px] font-medium text-text-primary">
                  {d.firstName} {d.lastName}{" "}
                  <span className="font-normal text-text-secondary">
                    · {d.relationship === "OTHER" && d.relationshipOther
                      ? d.relationshipOther
                      : optionLabel(DEPENDANT_RELATIONSHIP_OPTIONS, d.relationship)}
                  </span>
                </p>
                <p className="text-[12.5px] text-text-secondary">
                  {[
                    d.ageYears !== null ? `${d.dateOfBirthEstimated ? "About " : ""}${d.ageYears} years` : null,
                    d.idNumber ? `ID ${d.idNumber}` : null,
                    d.dependantCode ? `Dependant code ${d.dependantCode}` : null,
                  ]
                    .filter(Boolean)
                    .join(" · ") || "No age or ID recorded"}
                </p>
              </div>
              {!archived && (
                <button
                  type="button"
                  aria-label={`Remove ${d.firstName} ${d.lastName}`}
                  onClick={() => remove.mutate(d.id)}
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
            <Input label="First name" required value={draft.firstName} onChange={(e) => set("firstName")(e.target.value)} />
            <Input label="Surname" required value={draft.lastName} onChange={(e) => set("lastName")(e.target.value)} />
          </FormRow>
          <FormRow>
            <Input
              label="ID number"
              inputMode="numeric"
              placeholder="Optional"
              value={draft.idNumber}
              onChange={(e) => set("idNumber")(e.target.value)}
            />
            {fromId ? (
              <Input label="Age" readOnly tabIndex={-1} value={String(fromId.age)} hint="From the ID number." />
            ) : (
              <Input
                label="Age"
                inputMode="numeric"
                placeholder="Years, if there's no ID number"
                value={draft.age}
                onChange={(e) => set("age")(e.target.value)}
              />
            )}
          </FormRow>
          <FormRow>
            <Select
              label="Relationship"
              required
              options={DEPENDANT_RELATIONSHIP_OPTIONS}
              placeholder="Select"
              value={draft.relationship}
              onChange={(e) => set("relationship")(e.target.value)}
            />
            <Input
              label="Dependant code"
              inputMode="numeric"
              placeholder="e.g. 01"
              value={draft.dependantCode}
              onChange={(e) => set("dependantCode")(e.target.value)}
            />
          </FormRow>
          {draft.relationship === "OTHER" && (
            <Input
              label="How are they related?"
              required
              value={draft.relationshipOther}
              onChange={(e) => set("relationshipOther")(e.target.value)}
            />
          )}
          {add.isError && (
            <p className="text-[13px] text-critical-600">
              {add.error instanceof ApiError ? add.error.message : "Couldn't add the dependant."}
            </p>
          )}
          <div className="flex justify-end gap-2">
            <Button variant="secondary" size="md" onClick={() => setAdding(false)}>
              Cancel
            </Button>
            <Button size="md" loading={add.isPending} disabled={!complete} onClick={() => add.mutate()}>
              Add dependant
            </Button>
          </div>
        </div>
      )}
      {remove.isError && (
        <p className="mt-2 text-[13px] text-critical-600">
          {remove.error instanceof ApiError ? remove.error.message : "Couldn't remove that dependant."}
        </p>
      )}
    </section>
  );
}
