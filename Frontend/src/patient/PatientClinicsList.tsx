import { useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Building2, FolderPlus, Plus } from "lucide-react";
import { joinClinic, type PatientClinic } from "@/shared/api/patientRegistration";
import { getFacilities } from "@/shared/api/facilities";
import { ApiError } from "@/shared/api/client";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import { clinicsQueryKey, usePatientClinics } from "./patientProfileView";

const JOINED_LABEL: Record<PatientClinic["howJoined"], string> = {
  REGISTERED_HERE: "Registered here",
  FROM_ANOTHER_CLINIC: "Joined from another clinic",
  FIRST_VISIT: "Added at their first visit here",
};

const dateFormat = new Intl.DateTimeFormat("en-ZA", { day: "numeric", month: "short", year: "numeric" });

// The patient record's clinics (Registration details card): where they were
// registered, the other clinics they attend, and each clinic's file number.
// A clinic without a file number can be given one; the patient can be added
// to another clinic.
export function PatientClinicsList({ patientId, archived }: { patientId: string; archived: boolean }) {
  const queryClient = useQueryClient();
  const clinicsQuery = usePatientClinics(patientId);
  const facilitiesQuery = useQuery({ queryKey: ["facilities"], queryFn: getFacilities });
  const clinics = clinicsQuery.data?.clinics ?? [];
  const notYet = useMemo(
    () =>
      (facilitiesQuery.data ?? []).filter(
        (f) => (f.type === "CLINIC" || f.type === "HOSPITAL") && !clinics.some((c) => c.facilityId === f.id),
      ),
    [facilitiesQuery.data, clinics],
  );
  const refresh = () => queryClient.invalidateQueries({ queryKey: clinicsQueryKey(patientId) });

  // Either giving a file number at a clinic they attend, or adding them to a new clinic.
  const [editing, setEditing] = useState<{ facilityId: string; newClinic: boolean } | null>(null);
  const [fileNumber, setFileNumber] = useState("");
  const save = useMutation({
    mutationFn: () => joinClinic(patientId, (editing as { facilityId: string }).facilityId, fileNumber),
    onSuccess: () => {
      setEditing(null);
      setFileNumber("");
      refresh();
    },
  });
  const close = () => {
    setEditing(null);
    setFileNumber("");
    save.reset();
  };

  return (
    <section id="clinics" className="mt-5 scroll-mt-6 border-t border-border-subtle pt-4">
      <div className="mb-2 flex items-center justify-between gap-3">
        <h3 className="text-[13.5px] font-semibold text-text-primary">Clinics</h3>
        {!archived && !editing && notYet.length > 0 && (
          <button
            type="button"
            onClick={() => setEditing({ facilityId: notYet[0].id, newClinic: true })}
            className="inline-flex items-center gap-1.5 text-[13px] font-medium text-text-accent hover:underline"
          >
            <Plus className="size-3.5" aria-hidden />
            Add to a clinic
          </button>
        )}
      </div>
      {clinicsQuery.isLoading ? (
        <p className="text-[13px] text-text-secondary">Loading…</p>
      ) : clinics.length === 0 ? (
        <p className="text-[13px] text-text-secondary">Not linked to a clinic yet.</p>
      ) : (
        <ul className="divide-y divide-border-subtle rounded-lg border border-border-subtle">
          {clinics.map((c) => (
            <ClinicRow
              key={c.id}
              clinic={c}
              archived={archived}
              onAddFileNumber={() => setEditing({ facilityId: c.facilityId, newClinic: false })}
              editing={!!editing && !editing.newClinic && editing.facilityId === c.facilityId}
            />
          ))}
        </ul>
      )}
      {editing && (
        <div className="mt-3 flex flex-wrap items-end gap-2 rounded-lg border border-border-subtle p-3">
          {editing.newClinic ? (
            <div className="w-60">
              <Select
                label="Clinic"
                options={notYet.map((f) => ({ value: f.id, label: f.name }))}
                value={editing.facilityId}
                onChange={(e) => setEditing({ facilityId: e.target.value, newClinic: true })}
              />
            </div>
          ) : (
            <p className="w-full text-[13px] text-text-secondary">
              File number at {clinics.find((c) => c.facilityId === editing.facilityId)?.facilityName}
            </p>
          )}
          <div className="w-48">
            <Input
              label={editing.newClinic ? "File number (optional)" : "File number"}
              value={fileNumber}
              onChange={(e) => setFileNumber(e.target.value)}
              placeholder="e.g. 10234"
            />
          </div>
          <Button
            size="md"
            loading={save.isPending}
            disabled={!editing.newClinic && !fileNumber.trim()}
            onClick={() => save.mutate()}
          >
            {editing.newClinic ? "Add to clinic" : "Save"}
          </Button>
          <Button variant="secondary" size="md" onClick={close}>
            Cancel
          </Button>
          {save.isError && (
            <p className="w-full text-[13px] text-critical-600">
              {save.error instanceof ApiError ? save.error.message : "Couldn't save. Try again."}
            </p>
          )}
        </div>
      )}
    </section>
  );
}

function ClinicRow({
  clinic,
  archived,
  editing,
  onAddFileNumber,
}: {
  clinic: PatientClinic;
  archived: boolean;
  editing: boolean;
  onAddFileNumber: () => void;
}) {
  return (
    <li className="flex flex-wrap items-center justify-between gap-3 px-3.5 py-2.5">
      <div className="flex min-w-0 items-center gap-2.5">
        <Building2 className="size-4 shrink-0 text-text-secondary" aria-hidden />
        <div className="min-w-0">
          <p className="text-[13.5px] font-medium text-text-primary">{clinic.facilityName}</p>
          <p className="text-[12.5px] text-text-secondary">
            {JOINED_LABEL[clinic.howJoined]} ·{" "}
            {dateFormat.format(new Date(clinic.joinedAt))}
          </p>
        </div>
      </div>
      {clinic.fileNumber ? (
        <span className="rounded-lg border border-border-subtle px-2.5 py-1 font-mono text-[13px] font-semibold text-text-primary">
          File {clinic.fileNumber}
        </span>
      ) : (
        !archived &&
        !editing && (
          <button
            type="button"
            onClick={onAddFileNumber}
            className="inline-flex items-center gap-1.5 text-[13px] font-medium text-text-accent hover:underline"
          >
            <FolderPlus className="size-3.5" aria-hidden />
            Add file number
          </button>
        )
      )}
    </li>
  );
}
