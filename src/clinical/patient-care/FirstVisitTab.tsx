import { useState, type ReactNode } from "react";
import { Link } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { CheckCircle2, ChevronDown, ChevronRight, CircleDashed, History, UserRound } from "lucide-react";
import { ApiError } from "@/shared/api/client";
import {
  clinicalFormsKey,
  getClinicalFormHistory,
  getClinicalForms,
  saveClinicalForm,
  type ClinicalForm,
  type ClinicalFormEntry,
  type FormAnswers,
} from "@/shared/api/patientCare";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Modal } from "@/pharmacy/components/Modal";
import { ClinicalFormFields, answerSummary, cleanAnswers } from "./ClinicalFormFields";
import { formatDateTime } from "./format";

const GROUP = "FIRST_VISIT";
const historyKey = (patientId: string, code: string) => ["clinical-forms", patientId, GROUP, code, "history"] as const;

// Tshwane's First Visit forms: the patient's profile (social, lifestyle,
// existing conditions, reproductive health). The answers belong to the
// patient: they show here on every later visit and on the patient record,
// and can be updated from either. Each save keeps the earlier version.
//
// visitId: on Patient Care the visit an update is recorded on; on the patient
// record there is none.
export function FirstVisitForms({
  patientId,
  visitId,
  canEdit,
  showPatientLink = false,
}: {
  patientId: string;
  visitId?: string;
  canEdit: boolean;
  showPatientLink?: boolean;
}) {
  const forms = useQuery({ queryKey: clinicalFormsKey(patientId, GROUP), queryFn: () => getClinicalForms(patientId, GROUP) });
  const [editing, setEditing] = useState<ClinicalForm | null>(null);
  const [expanded, setExpanded] = useState<string | null>(null);
  const entryOf = (code: string) => forms.data?.entries.find((e) => e.formCode === code);

  return (
    <Card className="p-5">
      <h2 className="text-[15px] font-semibold text-text-primary">First visit</h2>
      <p className="mt-0.5 text-[13px] text-text-secondary">
        The patient's profile. It stays on their record for every later visit; update it when something changes.
      </p>
      <ul className="mt-4 divide-y divide-border-subtle rounded-xl border border-border-subtle">
        {showPatientLink && (
          <Row
            icon={<UserRound className="size-5 text-text-secondary" aria-hidden />}
            title="View patient details"
            detail="Contact details, next of kin and allergies on the patient record"
            actions={
              <Link
                to={`/app/patients/${patientId}`}
                className="inline-flex items-center gap-1 text-[13.5px] font-medium text-brand-600 hover:underline"
              >
                Open record <ChevronRight className="size-4" aria-hidden />
              </Link>
            }
          />
        )}
        {forms.isLoading && <li className="p-4 text-[13px] text-text-secondary">Loading forms…</li>}
        {forms.isError && <li className="p-4 text-[13px] text-critical-600">The forms couldn't be loaded.</li>}
        {(forms.data?.forms ?? []).map((form) => {
          const entry = entryOf(form.code);
          const open = expanded === form.code;
          return (
            <Row
              key={form.code}
              icon={
                entry ? (
                  <CheckCircle2 className="size-5 text-success-600" aria-hidden />
                ) : (
                  <CircleDashed className="size-5 text-text-secondary" aria-hidden />
                )
              }
              title={form.title}
              detail={entry ? captured(entry) : "Not captured yet"}
              actions={
                <>
                  {entry && (
                    <Button
                      variant="ghost"
                      aria-expanded={open}
                      icon={<ChevronDown className={clsx("size-4 transition-transform", open && "rotate-180")} aria-hidden />}
                      onClick={() => setExpanded(open ? null : form.code)}
                    >
                      {open ? "Hide answers" : "Answers"}
                    </Button>
                  )}
                  {canEdit && (
                    <Button variant="secondary" onClick={() => setEditing(form)}>
                      {entry ? "Update" : "Capture"}
                    </Button>
                  )}
                </>
              }
            >
              {open && entry && <EntryDetail patientId={patientId} form={form} entry={entry} />}
            </Row>
          );
        })}
      </ul>
      {editing && (
        <FormDialog
          patientId={patientId}
          visitId={visitId}
          form={editing}
          entry={entryOf(editing.code)}
          onClose={() => setEditing(null)}
        />
      )}
    </Card>
  );
}

// Patient Care -> First Visit.
export function FirstVisitTab({ patientId, visitId, canEdit }: { patientId: string; visitId: string; canEdit: boolean }) {
  return <FirstVisitForms patientId={patientId} visitId={visitId} canEdit={canEdit} showPatientLink />;
}

const captured = (e: ClinicalFormEntry) =>
  `Updated ${formatDateTime(e.recordedAt)}${e.recordedByName ? ` by ${e.recordedByName}` : ""}${
    e.visitNumber ? ` · visit ${e.visitNumber}` : " · on the patient record"
  }`;

function Row({
  icon,
  title,
  detail,
  actions,
  children,
}: {
  icon: ReactNode;
  title: string;
  detail: string;
  actions: ReactNode;
  children?: ReactNode;
}) {
  return (
    <li className="p-4">
      <div className="flex flex-wrap items-center gap-3">
        {icon}
        <div className="min-w-0 flex-1">
          <p className="text-[14px] font-semibold text-text-primary">{title}</p>
          <p className="text-[12.5px] text-text-secondary">{detail}</p>
        </div>
        <div className="flex flex-wrap items-center gap-2">{actions}</div>
      </div>
      {children}
    </li>
  );
}

function Answers({ form, answers }: { form: ClinicalForm; answers: FormAnswers }) {
  const sections = answerSummary(form, answers);
  return (
    <div className="grid gap-4 sm:grid-cols-2">
      {sections.map((s) => (
        <section key={s.title} aria-label={s.title}>
          <h4 className="mb-1.5 text-[11.5px] font-semibold uppercase tracking-wide text-text-secondary">{s.title}</h4>
          <dl className="flex flex-col gap-1">
            {s.items.map((i) => (
              <div key={i.label} className="flex flex-wrap gap-x-2 text-[13.5px]">
                <dt className="text-text-secondary">{/[?:]$/.test(i.label) ? i.label : `${i.label}:`}</dt>
                <dd className="font-medium text-text-primary">{i.value}</dd>
              </div>
            ))}
          </dl>
        </section>
      ))}
    </div>
  );
}

// The current answers and, on request, every earlier version.
function EntryDetail({ patientId, form, entry }: { patientId: string; form: ClinicalForm; entry: ClinicalFormEntry }) {
  const [showHistory, setShowHistory] = useState(false);
  const [openVersion, setOpenVersion] = useState<string | null>(null);
  const history = useQuery({
    queryKey: [...historyKey(patientId, form.code), entry.id],
    queryFn: () => getClinicalFormHistory(patientId, form.code),
    enabled: showHistory,
  });
  const earlier = (history.data ?? []).filter((e) => e.id !== entry.id);
  return (
    <div className="mt-3 rounded-xl bg-surface-sunken/60 p-4">
      <Answers form={form} answers={entry.answers} />
      <div className="mt-4 border-t border-border-subtle pt-3">
        <button
          type="button"
          aria-expanded={showHistory}
          onClick={() => setShowHistory(!showHistory)}
          className="inline-flex items-center gap-1.5 text-[13px] font-medium text-brand-600 hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
        >
          <History className="size-4" aria-hidden /> {showHistory ? "Hide earlier versions" : "Earlier versions"}
        </button>
        {showHistory &&
          (history.isLoading ? (
            <p className="mt-2 text-[13px] text-text-secondary">Loading…</p>
          ) : earlier.length === 0 ? (
            <p className="mt-2 text-[13px] text-text-secondary">This is the first version.</p>
          ) : (
            <ol aria-label="Earlier versions" className="mt-2 flex flex-col gap-2">
              {earlier.map((e) => (
                <li key={e.id} className="rounded-lg border border-border-subtle bg-surface-raised">
                  <button
                    type="button"
                    aria-expanded={openVersion === e.id}
                    onClick={() => setOpenVersion(openVersion === e.id ? null : e.id)}
                    className="flex w-full items-center gap-2 px-3 py-2 text-left text-[13px] text-text-primary hover:bg-surface-sunken/60"
                  >
                    <ChevronRight className={clsx("size-4 transition-transform", openVersion === e.id && "rotate-90")} aria-hidden />
                    {captured(e)}
                  </button>
                  {openVersion === e.id && (
                    <div className="border-t border-border-subtle p-3">
                      <Answers form={form} answers={e.answers} />
                    </div>
                  )}
                </li>
              ))}
            </ol>
          ))}
      </div>
    </div>
  );
}

function FormDialog({
  patientId,
  visitId,
  form,
  entry,
  onClose,
}: {
  patientId: string;
  visitId?: string;
  form: ClinicalForm;
  entry: ClinicalFormEntry | undefined;
  onClose: () => void;
}) {
  const queryClient = useQueryClient();
  // Updating starts from the current answers.
  const [answers, setAnswers] = useState<FormAnswers>(() => ({ ...entry?.answers }));
  const [error, setError] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: () => saveClinicalForm(visitId ? { visitId } : { patientId }, form.code, cleanAnswers(form, answers)),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: clinicalFormsKey(patientId, GROUP) });
      onClose();
    },
    onError: (e) => setError(e instanceof ApiError ? e.message : "The form wasn't saved. Try again."),
  });
  const empty = Object.keys(cleanAnswers(form, answers)).length === 0;

  return (
    <Modal
      open
      size="lg"
      title={form.title}
      description={entry ? `${captured(entry)}. Saving keeps this version in the history.` : undefined}
      onClose={onClose}
      dismissible={!save.isPending}
      footer={
        <div className="flex w-full flex-wrap items-center justify-end gap-2">
          <Button variant="ghost" onClick={() => setAnswers({})} disabled={save.isPending}>
            Clear
          </Button>
          <Button variant="secondary" onClick={onClose} disabled={save.isPending}>
            Cancel
          </Button>
          <Button loading={save.isPending} disabled={empty} onClick={() => save.mutate()}>
            Save
          </Button>
        </div>
      }
    >
      <ClinicalFormFields
        form={form}
        answers={answers}
        disabled={save.isPending}
        onChange={(key, value) => {
          setError(null);
          setAnswers((all) => {
            const next = { ...all };
            if (value === undefined) delete next[key];
            else next[key] = value;
            return next;
          });
        }}
      />
      {error && (
        <p role="alert" className="mt-4 rounded-lg bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
          {error}
        </p>
      )}
    </Modal>
  );
}
