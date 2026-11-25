import { useEffect } from "react";
import { useParams } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { Printer } from "lucide-react";
import { getProgressNotes, type ProgressNotes } from "@/shared/api/patientCare";
import { Button } from "@/shared/components/Button";
import { Modal } from "@/pharmacy/components/Modal";
import { formatDateTime, titleCase } from "./format";

export const progressNotesKey = (visitId: string) => ["progress-notes", visitId] as const;

// Tshwane's "Show Progress Notes": the visit's consultation record put
// together form by form, as each part was recorded, with who recorded it.
// The same content shows on screen (ProgressNotesModal), on paper
// (ProgressNotesPrintPage) and on the patient record.
export function ProgressNotesContent({ notes }: { notes: ProgressNotes }) {
  return (
    <article className="flex flex-col gap-5 text-[13.5px] text-text-primary">
      <header className="border-b border-border-subtle pb-4 text-center">
        <p className="text-[16px] font-semibold">{notes.clinicName ?? "Clinic"}</p>
        {(notes.clinicAddress || notes.clinicPhone) && (
          <p className="text-[12.5px] text-text-secondary">{[notes.clinicAddress, notes.clinicPhone].filter(Boolean).join(" · ")}</p>
        )}
        <h2 className="mt-3 text-[15px] font-semibold uppercase tracking-wide">Progress notes</h2>
      </header>
      {notes.groups.length > 0 && (notes.signatories.length === 0 || notes.unsigned > 0) && (
        <p className="rounded-lg border border-warning-500/50 bg-warning-50 px-3 py-2 text-center text-[13px] font-medium text-text-primary">
          {notes.signatories.length === 0
            ? "Not signed: these notes are a draft until a clinician signs them."
            : `${notes.unsigned} part${notes.unsigned === 1 ? " was" : "s were"} recorded or changed after signing and ${notes.unsigned === 1 ? "is" : "are"} not signed.`}
        </p>
      )}

      <dl className="grid grid-cols-1 gap-x-6 gap-y-1.5 sm:grid-cols-2 print:grid-cols-2">
        <Detail label="Patient" value={notes.patientName} />
        <Detail label="Visit no." value={notes.visitNumber} />
        <Detail label="Master patient index" value={notes.mpiNumber} />
        <Detail label="Visit date" value={notes.visitDate} />
        <Detail label="Age" value={notes.age} />
        <Detail label="Sex" value={titleCase(notes.sex)} />
        <Detail label="Clinician" value={notes.clinicianName} />
        <Detail label="Classification" value={notes.classifications.join("; ")} />
      </dl>

      <section className="grid gap-3 sm:grid-cols-2 print:grid-cols-2">
        <Box title="Diagnosis (this visit)">{notes.diagnoses.length ? notes.diagnoses.join("; ") : "None recorded"}</Box>
        <Box title="Allergies">{notes.allergies ?? "Not asked yet"}</Box>
        <Box title="Vital signs" wide>
          {notes.vitals ?? "No vital signs taken on this visit"}
        </Box>
      </section>

      {notes.groups.length === 0 ? (
        <p className="rounded-xl border border-dashed border-border-strong p-4 text-center text-text-secondary">
          Nothing has been recorded on the consultation forms for this visit yet.
        </p>
      ) : (
        notes.groups.map((group) => (
          <section key={group.title} className="break-inside-avoid-page">
            <h3 className="border-b-2 border-brand-500 pb-1 text-[14px] font-semibold">
              {group.title}
              {group.classifications && <span className="ml-2 text-[12px] font-normal text-text-secondary">{group.classifications}</span>}
            </h3>
            <div className="mt-2 flex flex-col gap-3">
              {group.sections.map((section) => (
                <div key={section.title} className="break-inside-avoid rounded-lg border border-border-subtle">
                  <p className="rounded-t-lg bg-surface-sunken px-3 py-1.5 text-[13px] font-semibold print:bg-[#e8f0fb]">{section.title}</p>
                  <dl className="divide-y divide-border-subtle">
                    {section.items.map((item, i) => (
                      <div key={`${item.label}-${i}`} className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)] gap-3 px-3 py-1.5">
                        <dt className="text-text-secondary">{item.label}</dt>
                        <dd className="whitespace-pre-line break-words">{item.value}</dd>
                      </div>
                    ))}
                  </dl>
                  {section.changeReason && (
                    <p className="px-3 pt-1 text-[12px] text-text-primary">Changed after signing: {section.changeReason}</p>
                  )}
                  <p className="px-3 pb-1.5 pt-1 text-right text-[11.5px] text-text-secondary">
                    {section.recordedByName ?? "Unknown"} · {formatDateTime(section.recordedAt)}
                    {section.version > 1 && ` · changed ${section.version - 1}×`}
                    {section.signed ? " · signed" : " · not signed"}
                  </p>
                </div>
              ))}
            </div>
          </section>
        ))
      )}

      {notes.signatories.length > 0 && (
        <footer className="mt-2 grid gap-4 border-t border-border-subtle pt-4 sm:grid-cols-2 print:grid-cols-2">
          {notes.signatories.map((s) => (
            <div key={`${s.name}-${s.signedAt}`} className="break-inside-avoid">
              <p className="text-[12px] text-text-secondary">Signed electronically {formatDateTime(s.signedAt)}</p>
              <p className="mb-2 mt-1 border-b border-text-primary/60" aria-hidden />
              <p className="font-semibold">{s.name}</p>
              <p className="text-[12.5px] text-text-secondary">
                {[s.designation, s.sancNumber && `SANC ${s.sancNumber}`, s.hpcsaNumber && `HPCSA ${s.hpcsaNumber}`].filter(Boolean).join(" · ") ||
                  "Clinician"}
              </p>
            </div>
          ))}
        </footer>
      )}
      <p className="text-right text-[11.5px] text-text-secondary">Printed {formatDateTime(notes.printedAt)}</p>
    </article>
  );
}

function Detail({ label, value }: { label: string; value: string | null | undefined }) {
  return (
    <div className="flex gap-2">
      <dt className="w-40 shrink-0 font-semibold">{label}</dt>
      <dd className="min-w-0 break-words">{value || "—"}</dd>
    </div>
  );
}

function Box({ title, children, wide }: { title: string; children: React.ReactNode; wide?: boolean }) {
  return (
    <div className={wide ? "sm:col-span-2 print:col-span-2" : undefined}>
      <p className="text-[12px] font-semibold uppercase tracking-wide text-text-secondary">{title}</p>
      <p className="mt-0.5">{children}</p>
    </div>
  );
}

// Like printVitals.ts: no "noopener" (the window must get this tab's
// session); the opener link is cut by hand instead.
const openPrint = (visitId: string) => {
  const tab = window.open(`/print/progress-notes/${visitId}`, "progress-notes-print", "width=900,height=1000");
  if (tab) tab.opener = null;
};

// On screen, from Patient Care -> Consultation or the patient record.
export function ProgressNotesModal({ visitId, onClose }: { visitId: string; onClose: () => void }) {
  const notes = useQuery({ queryKey: progressNotesKey(visitId), queryFn: () => getProgressNotes(visitId), staleTime: 0 });
  return (
    <Modal
      open
      size="xl"
      title="Progress notes"
      description="The visit's consultation record, as it was recorded."
      onClose={onClose}
      footer={
        <div className="flex w-full justify-end gap-2">
          <Button variant="secondary" onClick={onClose}>
            Close
          </Button>
          <Button onClick={() => openPrint(visitId)} disabled={!notes.data}>
            <Printer className="size-4" aria-hidden /> Print or save as PDF
          </Button>
        </div>
      }
    >
      {notes.isLoading && <p className="py-8 text-center text-text-secondary">Putting the notes together…</p>}
      {notes.isError && <p className="py-8 text-center text-critical-600">The progress notes couldn&apos;t be loaded. Try again.</p>}
      {notes.data && <ProgressNotesContent notes={notes.data} />}
    </Modal>
  );
}

// A standalone print route (no app chrome), like the vitals and prescription
// print pages: the browser's print dialog saves it as a PDF.
export function ProgressNotesPrintPage() {
  const { visitId } = useParams<{ visitId: string }>();
  const notes = useQuery({
    queryKey: progressNotesKey(visitId ?? ""),
    queryFn: () => getProgressNotes(visitId as string),
    enabled: !!visitId,
  });
  useEffect(() => {
    if (!notes.data) return;
    const timeout = setTimeout(() => window.print(), 250);
    return () => clearTimeout(timeout);
  }, [notes.data]);

  if (notes.isLoading) return <p className="p-6 text-center text-[14px] text-text-secondary">Loading the progress notes…</p>;
  if (notes.isError || !notes.data) {
    return <p className="p-6 text-center text-[14px] text-critical-600">Couldn&apos;t load the progress notes.</p>;
  }
  return (
    <div className="flex min-h-screen justify-center bg-surface-sunken p-6 print:min-h-0 print:bg-white print:p-0">
      <style>{`@media print { .notes-print, .notes-print * { -webkit-print-color-adjust: exact; print-color-adjust: exact; } }`}</style>
      {/* Paper is white whatever the device theme, so its text keeps the light theme's colours. */}
      <div data-theme="light" className="notes-print w-full max-w-[820px] rounded-[20px] border border-border-subtle bg-white p-8 shadow-card print:max-w-none print:rounded-none print:border-0 print:p-0 print:shadow-none">
        <ProgressNotesContent notes={notes.data} />
      </div>
      <button
        type="button"
        onClick={() => window.print()}
        className="fixed bottom-6 left-1/2 flex -translate-x-1/2 items-center gap-2 rounded-full bg-brand-500 px-5 py-3 text-[14px] font-semibold text-white shadow-lg print:hidden"
      >
        <Printer className="size-4" aria-hidden />
        Print again
      </button>
    </div>
  );
}
