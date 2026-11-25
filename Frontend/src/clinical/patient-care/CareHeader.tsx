import { useEffect, useRef, useState, type ReactNode } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Camera, DoorOpen, ListChecks, Pencil } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { ApiError } from "@/shared/api/client";
import { uploadPatientDocument } from "@/shared/api/patients";
import { assignClinician, listClinicians, visitCareKey, type VisitCare } from "@/shared/api/patientCare";
import type { VisitLookup } from "@/shared/api/visits";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { PhotoCapture } from "@/shared/components/PhotoCapture";
import { SearchSelect } from "@/shared/components/SearchSelect";
import { Modal } from "@/pharmacy/components/Modal";
import { PatientPhoto, patientDocumentsKey } from "@/patient/PatientPhoto";
import { ClassificationsDialog } from "./ClassificationsDialog";
import { ageInYears, formatDateTime, titleCase } from "./format";

// Who the patient is and what this visit is: the read-only details Tshwane
// fills in from the visit number, plus the three things the clinician sets
// here: the patient's photo, the clinician and the classifications.
export function CareHeader({ visit, care, canEdit }: { visit: VisitLookup; care: VisitCare; canEdit: boolean }) {
  const p = visit.patient;
  const [photoOpen, setPhotoOpen] = useState(false);
  const [classifying, setClassifying] = useState(false);
  // Until the clinician saves classifications, the visit's registration stream stands in.
  const fromRegistration = care.classifications.length === 0 && !!care.allocation;
  const shown = fromRegistration && care.allocation ? [care.allocation] : care.classifications;

  return (
    <Card className="overflow-hidden">
      <div className="flex flex-wrap items-center gap-4 border-b border-border-subtle p-5">
        <div className="relative">
          <PatientPhoto patientId={p.id} initials={`${p.firstName[0] ?? ""}${p.lastName[0] ?? ""}`} className="size-20" />
          {canEdit && (
            <button
              type="button"
              onClick={() => setPhotoOpen(true)}
              aria-label="Update the patient's photo"
              className="absolute -bottom-1.5 -right-1.5 flex size-8 items-center justify-center rounded-full border border-border-subtle bg-surface-raised text-text-secondary shadow-card hover:text-text-primary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
            >
              <Camera className="size-4" aria-hidden />
            </button>
          )}
        </div>
        <div className="min-w-0 flex-1">
          <p className="font-mono text-[13px] font-semibold text-text-secondary">{p.mpiNumber}</p>
          <p className="text-[18px] font-semibold text-text-primary">
            {p.firstName} {p.lastName}
          </p>
          <p className="text-[13.5px] text-text-secondary">
            {ageInYears(p.dateOfBirth)} years · {titleCase(p.gender)}
          </p>
        </div>
      </div>

      <dl className="grid grid-cols-2 gap-x-6 gap-y-4 p-5 md:grid-cols-4">
        <Fact label="Visit No" value={<span className="font-mono">{visit.visitNumber}</span>} />
        <Fact label="Visit date" value={formatDateTime(visit.visitDateTime)} />
        <Fact
          label="Consultation room"
          value={
            care.consultationRoomName ? (
              <span className="inline-flex items-center gap-1.5">
                <DoorOpen className="size-4 text-text-secondary" aria-hidden />
                {care.consultationRoomName}
              </span>
            ) : (
              <span className="text-text-secondary">Not assigned</span>
            )
          }
        />
        <Fact label="Clinic" value={visit.facilityName} />
      </dl>

      <div className="grid gap-5 border-t border-border-subtle p-5 md:grid-cols-[minmax(0,1fr)_minmax(0,1.6fr)]">
        <ClinicianPicker visit={visit} care={care} canEdit={canEdit} />
        <div>
          <div className="mb-1.5 flex items-center justify-between gap-2">
            <p className="text-[13px] font-medium text-text-primary">Classifications</p>
            {canEdit && (
              <Button
                variant="secondary"
                icon={care.classifications.length ? <Pencil className="size-4" aria-hidden /> : <ListChecks className="size-4" aria-hidden />}
                onClick={() => setClassifying(true)}
              >
                {care.classifications.length ? "Change classifications" : fromRegistration ? "Confirm classifications" : "Add classifications"}
              </Button>
            )}
          </div>
          {shown.length === 0 ? (
            <p className="text-[13px] text-text-secondary">None yet. Add the stream and reason the patient is here for.</p>
          ) : (
            <ul aria-label="Classifications" className="flex flex-wrap gap-2">
              {shown.map((c) => (
                <li
                  key={c.id ?? "registration"}
                  className="inline-flex items-center gap-2 rounded-full border border-border-subtle bg-surface-sunken py-1 pl-1 pr-3 text-[13px]"
                >
                  <span className="size-5 rounded-full" style={{ backgroundColor: c.streamColour }} aria-hidden />
                  <span className="font-medium text-text-primary">{c.streamName}</span>
                  {c.subStreamName && <span className="text-text-secondary">· {c.subStreamName}</span>}
                </li>
              ))}
            </ul>
          )}
          {fromRegistration && (
            <p className="mt-1.5 text-[12.5px] text-text-secondary">From registration (Add New Visit). Confirm or change it.</p>
          )}
        </div>
      </div>

      {photoOpen && <PhotoDialog patientId={p.id} onClose={() => setPhotoOpen(false)} />}
      {classifying && (
        <ClassificationsDialog visitId={visit.visitId} current={shown} onClose={() => setClassifying(false)} />
      )}
    </Card>
  );
}

function Fact({ label, value }: { label: string; value: ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="text-[11.5px] font-medium uppercase tracking-wide text-text-secondary">{label}</dt>
      <dd className="mt-0.5 text-[14px] text-text-primary">{value}</dd>
    </div>
  );
}

function ClinicianPicker({ visit, care, canEdit }: { visit: VisitLookup; care: VisitCare; canEdit: boolean }) {
  const queryClient = useQueryClient();
  const clinicians = useQuery({
    queryKey: ["clinicians", visit.facilityId],
    queryFn: () => listClinicians(visit.facilityId),
    staleTime: 5 * 60_000,
  });
  const options = (clinicians.data ?? []).map((c) => ({ value: c.id, label: c.name, detail: c.designation }));
  // Someone assigned earlier who no longer works here stays visible.
  if (care.clinicianUserId && !options.some((o) => o.value === care.clinicianUserId)) {
    options.unshift({ value: care.clinicianUserId, label: care.clinicianName ?? "Assigned clinician", detail: "No longer at this clinic" });
  }
  const save = useMutation({
    mutationFn: (id: string | null) => assignClinician(visit.visitId, id),
    onSuccess: (updated) => queryClient.setQueryData(visitCareKey(visit.visitId), updated),
  });

  // As in Tshwane: a visit with no clinician yet is filled in with the
  // clinician who is logged in, if they work at this clinic. Never replaces
  // someone already chosen, and only tried once per visit, so clearing the
  // field ("No clinician yet") sticks.
  const { user } = useAuth();
  const autoTried = useRef<string | null>(null);
  const isMe = !!user && care.clinicianUserId === user.id;
  const [autoFilled, setAutoFilled] = useState(false);
  useEffect(() => {
    if (!canEdit || !user || care.clinicianUserId || !clinicians.data || autoTried.current === visit.visitId) return;
    autoTried.current = visit.visitId;
    if (clinicians.data.some((c) => c.id === user.id)) {
      save.mutate(user.id, { onSuccess: () => setAutoFilled(true) });
    }
  }, [canEdit, user, care.clinicianUserId, clinicians.data, visit.visitId, save]);

  return (
    <SearchSelect
      label="Clinician"
      placeholder={clinicians.isLoading ? "Loading…" : "Search by name or role"}
      options={options}
      value={care.clinicianUserId ?? ""}
      disabled={!canEdit || save.isPending || clinicians.isLoading}
      onChange={(id) => save.mutate(id || null)}
      clearLabel="No clinician yet"
      emptyText={options.length ? "No clinician matches." : "No clinical staff work at this clinic yet."}
      hint={
        save.isPending
          ? "Saving…"
          : autoFilled && isMe
            ? "Filled in with you, as you're logged in. Change it if someone else is seeing the patient."
            : save.isSuccess
              ? "Saved"
              : "Who is seeing the patient on this visit."
      }
      error={save.isError ? (save.error instanceof ApiError ? save.error.message : "Not saved. Try again.") : undefined}
    />
  );
}

function PhotoDialog({ patientId, onClose }: { patientId: string; onClose: () => void }) {
  const queryClient = useQueryClient();
  const [file, setFile] = useState<File | null>(null);
  const upload = useMutation({
    mutationFn: () => uploadPatientDocument(patientId, "PATIENT_PHOTO", file as File),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: patientDocumentsKey(patientId) });
      onClose();
    },
  });
  return (
    <Modal
      open
      title="Patient photo"
      description="Upload a photo or take one with the camera. It's kept with the patient's record."
      onClose={onClose}
      dismissible={!upload.isPending}
      footer={
        <div className="flex w-full justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={upload.isPending}>
            Cancel
          </Button>
          <Button loading={upload.isPending} disabled={!file} onClick={() => upload.mutate()}>
            Save photo
          </Button>
        </div>
      }
    >
      <PhotoCapture file={file} onChange={setFile} disabled={upload.isPending} />
      {upload.isError && (
        <p role="alert" className="mt-3 rounded-lg bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
          {upload.error instanceof ApiError ? upload.error.message : "The photo wasn't saved. Try again."}
        </p>
      )}
    </Modal>
  );
}
