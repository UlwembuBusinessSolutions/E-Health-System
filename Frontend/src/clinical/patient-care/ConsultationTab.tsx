import { useState } from "react";
import { Link } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { BadgeCheck, CheckCircle2, ChevronDown, CircleDashed, Copy, Eye, FileText, History, PenLine, Pill, Printer } from "lucide-react";
import { ApiError } from "@/shared/api/client";
import type { VisitLookup } from "@/shared/api/visits";
import {
  CONSULTATION_STEPS,
  consultationFormsKey,
  getConsultationForms,
  getConsultationSectionHistory,
  saveConsultationSection,
  signConsultationNotes,
  type ConsultationFormView,
  type ConsultationItem,
  type ConsultationRecord,
  type ConsultationStep,
  type ClinicalForm,
  type FormAnswers,
  type FormRow,
  type VisitConsultationForms,
} from "@/shared/api/patientCare";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Modal } from "@/pharmacy/components/Modal";
import { ClinicalFormFields, cleanAnswers } from "./ClinicalFormFields";
import { ProgressNotesModal } from "./ProgressNotes";
import { formatDateTime } from "./format";

// Patient Care -> Consultation (Tshwane's Outpatients consultation forms).
// The visit's classifications open forms; most have four steps (Subjective,
// Objective, Assessment, Plan), some are one list. Each sub-form is saved on
// its own and every earlier version is kept. A sub-form several forms share
// (an examination, the progress notes) is recorded once for the visit. The
// Plan ends with the progress notes: the whole visit's record, printable.
export function ConsultationTab({ visit, canEdit }: { visit: VisitLookup; canEdit: boolean }) {
  const forms = useQuery({ queryKey: consultationFormsKey(visit.visitId), queryFn: () => getConsultationForms(visit.visitId) });
  const [open, setOpen] = useState<string | null>(null);
  const [editing, setEditing] = useState<{ form: ConsultationFormView; section: string } | null>(null);
  const [viewing, setViewing] = useState<ConsultationItem | null>(null);
  const [notesOpen, setNotesOpen] = useState(false);
  const [signing, setSigning] = useState(false);
  const [lastNotesOpen, setLastNotesOpen] = useState(false);

  if (forms.isLoading) return <Card className="p-5 text-[13px] text-text-secondary">Loading the consultation forms…</Card>;
  if (forms.isError || !forms.data) {
    return (
      <Card className="p-5 text-[13px] text-critical-600">
        The consultation forms couldn&apos;t be loaded.{" "}
        <button type="button" className="font-medium underline" onClick={() => void forms.refetch()}>
          Try again
        </button>
      </Card>
    );
  }
  const data = forms.data;
  const recordOf = (code: string) => data.records.find((r) => r.sectionCode === code);
  const expanded = open ?? data.forms[0]?.code ?? null;

  return (
    <Card className="p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="text-[15px] font-semibold text-text-primary">Consultation</h2>
          <p className="mt-0.5 text-[13px] text-text-secondary">
            The forms for this visit&apos;s classifications. Each part saves on its own, and earlier versions are kept.
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <Button variant="secondary" onClick={() => setNotesOpen(true)}>
            <FileText className="size-4" aria-hidden /> Show progress notes
          </Button>
          {canEdit && (
            <Link to={`/app/clinical/prescribe?visitId=${visit.visitId}`} className="inline-flex">
              <Button variant="secondary">
                <Pill className="size-4" aria-hidden /> Generate prescription
              </Button>
            </Link>
          )}
          {canEdit && data.records.length > 0 && (
            <Button onClick={() => setSigning(true)} disabled={!data.canSign} title={data.cannotSignReason ?? undefined}>
              <PenLine className="size-4" aria-hidden /> Sign notes
            </Button>
          )}
        </div>
      </div>
      <SignatureStatus data={data} canEdit={canEdit} />
      {data.lastVisit && (
        <p className="mt-3 flex flex-wrap items-center gap-x-2 gap-y-1 text-[13px] text-text-secondary">
          <History className="size-4" aria-hidden />
          Last consultation: {data.lastVisit.visitNumber} · {formatDateTime(data.lastVisit.visitDateTime)}
          {data.lastVisit.clinicName && ` · ${data.lastVisit.clinicName}`}
          <button type="button" className="font-medium text-brand-600 hover:underline" onClick={() => setLastNotesOpen(true)}>
            View its progress notes
          </button>
        </p>
      )}

      {data.fromAllocation && data.forms.length > 0 && (
        <p className="mt-3 rounded-lg border border-warning-500/40 bg-warning-50 px-3 py-2 text-[13px] text-text-primary">
          This visit hasn&apos;t been classified yet, so these forms come from the stream chosen at reception. Add the
          classifications above to get the right forms.
        </p>
      )}
      {data.forms.length === 0 && (
        <p className="mt-4 rounded-xl border border-dashed border-border-strong p-5 text-center text-[13.5px] text-text-secondary">
          Add the visit&apos;s classifications above. They decide which consultation forms open.
        </p>
      )}
      {data.classifications.some((c) => c.general) && (
        <p className="mt-3 text-[12.5px] text-text-secondary">
          {data.classifications
            .filter((c) => c.general)
            .map((c) => c.label)
            .join(", ")}{" "}
          has no form of its own for this patient&apos;s age and sex, so the general consultation form is used.
        </p>
      )}

      <ul className="mt-4 flex flex-col gap-3">
        {data.forms.map((form) => (
          <FormCard
            key={form.code}
            form={form}
            data={data}
            open={expanded === form.code}
            onToggle={() => setOpen(expanded === form.code ? "" : form.code)}
            recordOf={recordOf}
            onOpenSection={(section) => setEditing({ form, section })}
            onView={setViewing}
            onProgressNotes={() => setNotesOpen(true)}
          />
        ))}
      </ul>

      {editing && (
        <SectionEditor
          key={`${editing.form.code}-${editing.section}`}
          visitId={visit.visitId}
          data={data}
          form={editing.form}
          sectionCode={editing.section}
          canEdit={canEdit}
          onClose={() => setEditing(null)}
        />
      )}
      {viewing && (
        <Modal open size="md" title={viewing.title} onClose={() => setViewing(null)}>
          <p className="text-[14px] text-text-primary">
            {viewing.view === "VITALS" ? data.vitals ?? "No vital signs taken on this visit yet." : data.allergies ?? "Not asked yet."}
          </p>
          <p className="mt-3 text-[12.5px] text-text-secondary">
            {viewing.view === "VITALS" ? "Taken on Clinical Services → Vitals." : "Asked when the vitals were taken."}
          </p>
        </Modal>
      )}
      {notesOpen && <ProgressNotesModal visitId={visit.visitId} onClose={() => setNotesOpen(false)} />}
      {signing && <SignDialog visitId={visit.visitId} data={data} onClose={() => setSigning(false)} />}
      {lastNotesOpen && data.lastVisit && <ProgressNotesModal visitId={data.lastVisit.visitId} onClose={() => setLastNotesOpen(false)} />}
    </Card>
  );
}

// Who has signed the notes, and whether anything was recorded or changed since.
function SignatureStatus({ data, canEdit }: { data: VisitConsultationForms; canEdit: boolean }) {
  if (data.records.length === 0) return null;
  const last = data.signatures.at(-1);
  return (
    <div
      className={clsx(
        "mt-3 flex flex-wrap items-start gap-2 rounded-lg border px-3 py-2 text-[13px]",
        data.unsigned === 0 ? "border-success-500/40 bg-success-50" : "border-warning-500/40 bg-warning-50",
      )}
    >
      {data.unsigned === 0 ? (
        <BadgeCheck className="mt-0.5 size-4 shrink-0 text-success-600" aria-hidden />
      ) : (
        <PenLine className="mt-0.5 size-4 shrink-0 text-warning-600" aria-hidden />
      )}
      <div className="min-w-0 text-text-primary">
        {data.signatures.length === 0 ? (
          <p>Not signed yet. {data.unsigned} part{data.unsigned === 1 ? "" : "s"} recorded.</p>
        ) : (
          <>
            <p>
              {data.signatures.map((s) => `${s.signerName} (${formatDateTime(s.signedAt)})`).join(" · ")}
              {" signed."}
            </p>
            {data.unsigned > 0 && (
              <p className="mt-0.5">
                {data.unsigned} part{data.unsigned === 1 ? " was" : "s were"} recorded or changed after{" "}
                {last ? `${last.signerName} signed` : "signing"} and {data.unsigned === 1 ? "is" : "are"} not signed yet.
              </p>
            )}
          </>
        )}
        {canEdit && !data.canSign && data.cannotSignReason && data.unsigned > 0 && (
          <p className="mt-0.5 text-text-secondary">{data.cannotSignReason}</p>
        )}
      </div>
    </div>
  );
}

// Signing: what will be signed, and the statement the clinician signs.
function SignDialog({ visitId, data, onClose }: { visitId: string; data: VisitConsultationForms; onClose: () => void }) {
  const queryClient = useQueryClient();
  const [error, setError] = useState<string | null>(null);
  const sign = useMutation({
    mutationFn: () => signConsultationNotes(visitId),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: consultationFormsKey(visitId) });
      void queryClient.invalidateQueries({ queryKey: ["progress-notes", visitId] });
      onClose();
    },
    onError: (e) => setError(e instanceof ApiError ? e.message : "The notes weren't signed. Try again."),
  });
  const titles = data.records.map((r) => data.sections[r.sectionCode]?.title ?? r.summary.title);
  return (
    <Modal
      open
      size="md"
      title="Sign the consultation notes"
      description={`${data.records.length} part${data.records.length === 1 ? "" : "s"} recorded on this visit.`}
      onClose={onClose}
      dismissible={!sign.isPending}
      footer={
        <div className="flex w-full justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={sign.isPending}>
            Cancel
          </Button>
          <Button loading={sign.isPending} onClick={() => sign.mutate()}>
            <PenLine className="size-4" aria-hidden /> Sign
          </Button>
        </div>
      }
    >
      {error && (
        <p role="alert" className="mb-3 rounded-lg border border-critical-500/40 bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
          {error}
        </p>
      )}
      <p className="text-[13.5px] text-text-primary">
        I confirm that the consultation notes recorded on this visit are accurate and complete to the best of my knowledge, and I take
        responsibility for them.
      </p>
      <p className="mt-3 text-[12.5px] text-text-secondary">You are signing: {titles.join(", ")}.</p>
      <p className="mt-2 text-[12.5px] text-text-secondary">
        After signing, a change to any of these parts needs a reason, and the signed version is kept.
      </p>
    </Modal>
  );
}

function FormCard({
  form,
  data,
  open,
  onToggle,
  recordOf,
  onOpenSection,
  onView,
  onProgressNotes,
}: {
  form: ConsultationFormView;
  data: VisitConsultationForms;
  open: boolean;
  onToggle: () => void;
  recordOf: (code: string) => ConsultationRecord | undefined;
  onOpenSection: (section: string) => void;
  onView: (item: ConsultationItem) => void;
  onProgressNotes: () => void;
}) {
  const [step, setStep] = useState<ConsultationStep>("subjective");
  const all = form.layout === "SOAP" ? Object.values(form.steps ?? {}).flat() : form.items ?? [];
  const sections = all.filter((i) => i.section);
  const done = sections.filter((i) => recordOf(i.section as string)).length;
  const items = form.layout === "SOAP" ? form.steps?.[step] ?? [] : form.items ?? [];
  const lastStep = form.layout === "LIST" || step === "plan";
  const panelId = `form-${form.code}`;

  return (
    <li className="rounded-xl border border-border-subtle">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={panelId}
        onClick={onToggle}
        className="flex w-full items-center gap-3 rounded-xl px-4 py-3 text-left hover:bg-surface-sunken/60"
      >
        <span className="min-w-0 flex-1">
          <span className="block text-[14.5px] font-semibold text-text-primary">{form.title}</span>
          <span className="mt-0.5 block text-[12.5px] text-text-secondary">{form.classifications.join(" · ")}</span>
        </span>
        <span className={clsx("shrink-0 rounded-full px-2.5 py-0.5 text-[12px] font-medium", done > 0 ? "bg-success-50 text-success-600" : "bg-surface-sunken text-text-secondary")}>
          {done} of {sections.length} recorded
        </span>
        <ChevronDown className={clsx("size-4 shrink-0 text-text-secondary transition-transform", open && "rotate-180")} aria-hidden />
      </button>
      {open && (
        <div id={panelId} className="border-t border-border-subtle px-4 pb-4 pt-3">
          {form.layout === "SOAP" && (
            <div role="tablist" aria-label={`${form.title} steps`} className="mb-3 flex gap-1 overflow-x-auto [scrollbar-width:none]">
              {CONSULTATION_STEPS.map((s) => {
                const stepSections = (form.steps?.[s.value] ?? []).filter((i) => i.section);
                const stepDone = stepSections.filter((i) => recordOf(i.section as string)).length;
                return (
                  <button
                    key={s.value}
                    type="button"
                    role="tab"
                    aria-selected={step === s.value}
                    onClick={() => setStep(s.value)}
                    className={clsx(
                      "inline-flex shrink-0 items-center gap-1.5 rounded-lg px-3 py-1.5 text-[13px] font-medium",
                      step === s.value ? "bg-brand-500 text-white" : "text-text-secondary hover:bg-surface-sunken",
                    )}
                  >
                    {s.label}
                    {stepSections.length > 0 && (
                      <span className={clsx("text-[11.5px]", step === s.value ? "text-white/80" : "text-text-secondary")}>
                        {stepDone}/{stepSections.length}
                      </span>
                    )}
                  </button>
                );
              })}
            </div>
          )}
          {items.length === 0 ? (
            <p className="text-[13px] text-text-secondary">Nothing to record in this step.</p>
          ) : (
            <ul className="grid gap-2 sm:grid-cols-2">
              {items.map((item) => {
                const record = item.section ? recordOf(item.section) : undefined;
                const shared = item.section ? data.sections[item.section]?.shared : false;
                return (
                  <li key={item.section ?? item.view}>
                    <button
                      type="button"
                      onClick={() => (item.section ? onOpenSection(item.section) : onView(item))}
                      className="flex w-full items-start gap-2.5 rounded-lg border border-border-subtle px-3 py-2.5 text-left hover:border-brand-400 hover:bg-brand-500/5"
                    >
                      {item.view ? (
                        <Eye className="mt-0.5 size-4 shrink-0 text-text-secondary" aria-hidden />
                      ) : record && record.signedVersion >= record.version ? (
                        <BadgeCheck className="mt-0.5 size-4 shrink-0 text-success-600" aria-label="Signed" />
                      ) : record ? (
                        <CheckCircle2 className="mt-0.5 size-4 shrink-0 text-success-600" aria-label="Recorded" />
                      ) : (
                        <CircleDashed className="mt-0.5 size-4 shrink-0 text-text-secondary" aria-label="Not recorded" />
                      )}
                      <span className="min-w-0">
                        <span className="block text-[13.5px] font-medium text-text-primary">{item.title}</span>
                        <span className="block text-[12px] text-text-secondary">
                          {item.view
                            ? "View"
                            : record
                              ? `${record.recordedByName ?? "Recorded"} · ${formatDateTime(record.recordedAt)}${shared && record.formCode !== form.code ? " · on another form" : ""}${record.signedVersion >= record.version ? " · signed" : record.signedVersion > 0 ? " · changed after signing" : ""}`
                              : item.section && data.previous[item.section]
                                ? `Not recorded · last visit ${formatDateTime(data.previous[item.section].visitDateTime)}`
                                : "Not recorded"}
                        </span>
                      </span>
                    </button>
                  </li>
                );
              })}
            </ul>
          )}
          {lastStep && (
            <div className="mt-3 flex flex-wrap gap-2 border-t border-border-subtle pt-3">
              <Button variant="secondary" onClick={onProgressNotes}>
                <Printer className="size-4" aria-hidden /> Show progress notes
              </Button>
              <Link to={`/app/clinical/prescribe?visitId=${data.visitId}`} className="inline-flex">
                <Button variant="secondary">
                  <Pill className="size-4" aria-hidden /> Generate prescription
                </Button>
              </Link>
            </div>
          )}
          {form.notYetAvailable.length > 0 && (
            <p className="mt-3 text-[12px] text-text-secondary">Not available here yet: {form.notYetAvailable.join(", ")}.</p>
          )}
        </div>
      )}
    </li>
  );
}

// One sub-form: fill it in, see who recorded what and when, save a new version.
function SectionEditor({
  visitId,
  data,
  form,
  sectionCode,
  canEdit,
  onClose,
}: {
  visitId: string;
  data: VisitConsultationForms;
  form: ConsultationFormView;
  sectionCode: string;
  canEdit: boolean;
  onClose: () => void;
}) {
  const queryClient = useQueryClient();
  const section = data.sections[sectionCode];
  const [record, setRecord] = useState<ConsultationRecord | undefined>(() => data.records.find((r) => r.sectionCode === sectionCode));
  const [answers, setAnswers] = useState<FormAnswers>(() => ({ ...record?.answers }));
  const [error, setError] = useState<{ message: string; conflict: boolean } | null>(null);
  const [showHistory, setShowHistory] = useState(false);
  const [reason, setReason] = useState("");
  const signed = !!record && record.signedVersion >= record.version;
  const previous = data.previous[sectionCode];
  const [showPrevious, setShowPrevious] = useState(() => !record && !!previous);
  const [copied, setCopied] = useState(false);
  const [confirmCopy, setConfirmCopy] = useState(false);
  function startFromLast() {
    if (!previous) return;
    const hasOwn = Object.keys(cleanAnswers(section.form, answers)).length > 0;
    if (hasOwn && !confirmCopy) {
      setConfirmCopy(true);
      return;
    }
    setAnswers(copyWithoutDates(section.form, previous.answers));
    setCopied(true);
    setConfirmCopy(false);
  }
  const history = useQuery({
    queryKey: ["consultation-forms", visitId, "history", sectionCode, record?.version ?? 0],
    queryFn: () => getConsultationSectionHistory(visitId, sectionCode),
    enabled: showHistory && !!record,
  });

  const save = useMutation({
    mutationFn: () =>
      saveConsultationSection(visitId, sectionCode, {
        formCode: form.code,
        baseVersion: record?.version ?? 0,
        answers: cleanAnswers(section.form, answers),
        changeReason: signed ? reason.trim() : undefined,
      }),
    onSuccess: (saved) => {
      queryClient.setQueryData<VisitConsultationForms>(consultationFormsKey(visitId), (old) =>
        old ? { ...old, records: [...old.records.filter((r) => r.sectionCode !== sectionCode), saved] } : old,
      );
      // The signing summary (what is unsigned, who can sign) is worked out on the server.
      void queryClient.invalidateQueries({ queryKey: consultationFormsKey(visitId) });
      void queryClient.invalidateQueries({ queryKey: ["progress-notes", visitId] });
      onClose();
    },
    onError: (e) =>
      setError({
        message: e instanceof ApiError ? e.message : "It wasn't saved. Check the connection and try again.",
        conflict: e instanceof ApiError && e.status === 409,
      }),
  });

  // After a conflict: load what the other person saved, then make the change again on top of it.
  async function loadLatest() {
    const fresh = await queryClient.fetchQuery({ queryKey: consultationFormsKey(visitId), queryFn: () => getConsultationForms(visitId) });
    const latest = fresh.records.find((r) => r.sectionCode === sectionCode);
    setRecord(latest);
    setAnswers({ ...latest?.answers });
    setReason("");
    setError(null);
  }

  if (!section) return null;
  const empty = Object.keys(cleanAnswers(section.form, answers)).length === 0;
  const describe = record
    ? `Recorded by ${record.recordedByName ?? "someone"}, ${formatDateTime(record.recordedAt)}${record.version > 1 ? ` (changed ${record.version - 1}×)` : ""}.`
    : "Not recorded yet.";

  return (
    <Modal
      open
      size="lg"
      title={section.title}
      description={`${describe}${section.shared ? " Shared by the visit's forms: recorded once for the visit." : ""}`}
      onClose={onClose}
      dismissible={!save.isPending}
      footer={
        <div className="flex w-full flex-wrap items-center justify-between gap-2">
          <div>
            {record && (
              <Button variant="ghost" onClick={() => setShowHistory((v) => !v)}>
                <History className="size-4" aria-hidden /> {showHistory ? "Hide history" : "History"}
              </Button>
            )}
          </div>
          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" onClick={onClose} disabled={save.isPending}>
              {canEdit ? "Cancel" : "Close"}
            </Button>
            {canEdit && (
              <Button loading={save.isPending} disabled={empty || error?.conflict || (signed && !reason.trim())} onClick={() => save.mutate()}>
                Save
              </Button>
            )}
          </div>
        </div>
      }
    >
      {error && (
        <div role="alert" className="mb-4 rounded-lg border border-critical-500/40 bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
          {error.message}
          {error.conflict && (
            <button type="button" onClick={() => void loadLatest()} className="ml-2 font-semibold underline">
              Load what they saved
            </button>
          )}
        </div>
      )}
      {showHistory && (
        <div className="mb-5 rounded-xl border border-border-subtle bg-surface-sunken/40 p-3">
          <p className="mb-2 text-[12px] font-semibold uppercase tracking-wide text-text-secondary">Every version</p>
          {history.isLoading && <p className="text-[13px] text-text-secondary">Loading…</p>}
          <ol className="flex flex-col gap-3">
            {(history.data ?? []).map((v) => (
              <li key={v.version} className="text-[13px]">
                <p className="font-medium text-text-primary">
                  Version {v.version} · {v.recordedByName ?? "Unknown"} · {formatDateTime(v.recordedAt)}
                </p>
                {v.changeReason && <p className="text-text-primary">Changed after signing: {v.changeReason}</p>}
                <ul className="mt-1 text-text-secondary">
                  {v.summary.items.map((item, i) => (
                    <li key={`${item.label}-${i}`} className="whitespace-pre-line">
                      <span className="font-medium text-text-primary">{item.label}:</span> {item.value}
                    </li>
                  ))}
                </ul>
              </li>
            ))}
          </ol>
        </div>
      )}
      {previous && (
        <div className="mb-4 rounded-xl border border-border-subtle bg-surface-sunken/40 p-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <button type="button" onClick={() => setShowPrevious((v) => !v)} className="text-left text-[13px] font-medium text-text-primary">
              Last visit: {previous.visitNumber} · {formatDateTime(previous.visitDateTime)} · {previous.recordedByName ?? "Unknown"}
              {previous.signed ? " · signed" : " · not signed"}
              <span className="ml-1 text-brand-600">{showPrevious ? "Hide" : "Show"}</span>
            </button>
            {canEdit && (
              <Button variant="secondary" onClick={startFromLast}>
                <Copy className="size-4" aria-hidden /> {confirmCopy ? "Replace what you've entered?" : "Start from last visit"}
              </Button>
            )}
          </div>
          {showPrevious && (
            <ul className="mt-2 text-[13px] text-text-secondary">
              {previous.summary.items.map((item, i) => (
                <li key={`${item.label}-${i}`} className="whitespace-pre-line">
                  <span className="font-medium text-text-primary">{item.label}:</span> {item.value}
                </li>
              ))}
            </ul>
          )}
          {copied && (
            <p role="status" className="mt-2 text-[12.5px] text-text-primary">
              Copied from the last visit. Check every answer before saving; dates are left blank.
            </p>
          )}
        </div>
      )}
      {signed && canEdit && (
        <div className="mb-4 rounded-lg border border-warning-500/40 bg-warning-50 px-3 py-2">
          <p className="text-[13px] text-text-primary">This part is signed. A change keeps the signed version and needs a reason.</p>
          <label htmlFor="cf-change-reason" className="mt-2 block text-[13px] font-medium text-text-primary">
            Reason for the change
          </label>
          <textarea
            id="cf-change-reason"
            rows={2}
            maxLength={500}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            className="mt-1 w-full rounded-lg border border-border-strong bg-surface-raised px-3 py-2 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
          />
        </div>
      )}
      <ClinicalFormFields
        form={section.form}
        answers={answers}
        disabled={!canEdit || save.isPending}
        onChange={(key, value) => {
          if (!error?.conflict) setError(null);
          setAnswers((all) => {
            const next = { ...all };
            if (value === undefined) delete next[key];
            else next[key] = value;
            return next;
          });
        }}
      />
    </Modal>
  );
}

// The last visit's answers as a starting point: dates are left out (a
// follow-up or test date from last time would be wrong now), and so are
// questions this form no longer has.
function copyWithoutDates(form: ClinicalForm, answers: FormAnswers): FormAnswers {
  const copy: FormAnswers = {};
  for (const section of form.sections) {
    for (const field of section.fields) {
      const value = answers[field.key];
      if (value === undefined || field.type === "DATE") continue;
      if (field.type === "ROWS" && Array.isArray(value)) {
        const dateColumns = new Set((field.columns ?? []).filter((c) => c.type === "DATE").map((c) => c.key));
        const rows = (value as FormRow[])
          .map((row) => Object.fromEntries(Object.entries(row).filter(([k]) => !dateColumns.has(k))))
          .filter((row) => Object.keys(row).length > 0);
        if (rows.length > 0) copy[field.key] = rows;
        continue;
      }
      copy[field.key] = value;
    }
  }
  return copy;
}
