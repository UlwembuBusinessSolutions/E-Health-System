import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { FileText } from "lucide-react";
import { getPatientConsultationNotes } from "@/shared/api/patientCare";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { ProgressNotesModal } from "./ProgressNotes";
import { formatDateTime } from "./format";

// The patient record's Clinical notes tab: every visit with consultation
// forms recorded, newest first, each opening its progress notes.
export function ConsultationNotesList({ patientId }: { patientId: string }) {
  const notes = useQuery({ queryKey: ["consultation-notes", patientId], queryFn: () => getPatientConsultationNotes(patientId) });
  const [open, setOpen] = useState<string | null>(null);

  return (
    <Card className="p-5">
      <h2 className="text-[15px] font-semibold text-text-primary">Clinical notes</h2>
      <p className="mt-0.5 text-[13px] text-text-secondary">
        What was recorded on the consultation forms (Patient Care → Consultation), visit by visit.
      </p>
      {notes.isLoading && <p className="mt-4 text-[13px] text-text-secondary">Loading…</p>}
      {notes.isError && <p className="mt-4 text-[13px] text-critical-600">The clinical notes couldn&apos;t be loaded.</p>}
      {notes.data?.length === 0 && (
        <p className="mt-4 rounded-xl border border-dashed border-border-strong p-5 text-center text-[13.5px] text-text-secondary">
          No consultation forms have been recorded for this patient yet.
        </p>
      )}
      <ul className="mt-4 divide-y divide-border-subtle rounded-xl border border-border-subtle">
        {(notes.data ?? []).map((visit) => (
          <li key={visit.visitId} className="flex flex-wrap items-center gap-3 px-4 py-3">
            <div className="min-w-0 flex-1">
              <p className="text-[14px] font-semibold text-text-primary">
                {visit.visitNumber}
                <span
                  className={`ml-2 rounded-full px-2 py-0.5 text-[11.5px] font-medium ${visit.signed ? "bg-success-50 text-success-600" : "bg-warning-50 text-warning-600"}`}
                >
                  {visit.signed ? "Signed" : "Not signed"}
                </span>
                <span className="ml-2 font-normal text-text-secondary">
                  {formatDateTime(visit.visitDateTime)}
                  {visit.clinicName && ` · ${visit.clinicName}`}
                </span>
              </p>
              <p className="mt-0.5 truncate text-[12.5px] text-text-secondary" title={visit.sectionTitles.join(", ")}>
                {visit.sectionsRecorded} part{visit.sectionsRecorded === 1 ? "" : "s"} recorded: {visit.sectionTitles.join(", ")}
              </p>
            </div>
            <Button variant="secondary" onClick={() => setOpen(visit.visitId)}>
              <FileText className="size-4" aria-hidden /> Progress notes
            </Button>
          </li>
        ))}
      </ul>
      {open && <ProgressNotesModal visitId={open} onClose={() => setOpen(null)} />}
    </Card>
  );
}
