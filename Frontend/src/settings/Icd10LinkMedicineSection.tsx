import { useState, type FormEvent } from "react";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { Check, Pencil, Pill, Plus, Trash2, X } from "lucide-react";
import {
  conditionOptions,
  createDiagnosis,
  diagnosesKey,
  diagnosisMedicines,
  guidelineSummary,
  importGuideline,
  linkMedicine,
  listDiagnoses,
  listGuidelineLines,
  resolveGuidelineLine,
  unlinkMedicine,
  updateDiagnosis,
  type DiagnosisFilter,
  type DiagnosisRow,
  type GuidelineImportSummary,
  type GuidelineLine,
  type LineStatusFilter,
} from "@/shared/api/referenceData";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import { Modal } from "@/pharmacy/components/Modal";
import { PaginationFooter } from "@/pharmacy/components/PaginationFooter";
import { ImportCard, Notice, ProductPicker, SearchBox, errorText } from "./referenceUi";

// System Settings -> ICD-10 -> Link Medicine: which Product Catalogue
// products each diagnosis is treated with. Generate Prescription fills these
// in when the diagnosis is chosen, so a diagnosis only offers medicines meant
// for it. Filled from the Standard Treatment Guideline spreadsheet (import it
// again on a new system; decisions already made are kept); new medicines and
// diagnoses are added here.
export function Icd10LinkMedicineSection({ canEdit = true }: { canEdit?: boolean }) {
  const queryClient = useQueryClient();
  const [tab, setTab] = useState<"diagnoses" | "review">("diagnoses");
  const [notice, setNotice] = useState<{ tone: "info" | "error"; text: string } | null>(null);
  const [result, setResult] = useState<GuidelineImportSummary | null>(null);
  const summary = useQuery({ queryKey: ["admin", "icd10", "guideline-summary"], queryFn: guidelineSummary });
  const refresh = () => queryClient.invalidateQueries({ queryKey: ["admin", "icd10"] });
  const runImport = useMutation({
    mutationFn: importGuideline,
    onSuccess: (s) => {
      setResult(s);
      setNotice(null);
      void refresh();
    },
    onError: (e) => setNotice({ tone: "error", text: errorText(e, "The guideline wasn't imported.") }),
  });
  const counts = summary.data?.counts;
  const toReview = counts ? counts.suggested + counts.unmatched : 0;
  const last = summary.data?.imports[0];

  return (
    <div className="space-y-4">
      {canEdit && <ImportCard
        title="Import the Standard Treatment Guideline"
        accept=".xlsx,.csv"
        busy={runImport.isPending}
        onImport={(f) => runImport.mutate(f)}
        description={
          <>
            The spreadsheet with the columns Condition Diagnosis, Diagnosis and Medication. Every line is kept. A medicine
            that matches a Product Catalogue product is linked; a close match waits for you to confirm it; one the catalogue
            doesn&apos;t have stays on the review list until the product is added. Importing again never duplicates links and
            keeps your decisions.
            {last && (
              <span className="mt-1 block">
                Last imported: {last.fileName} by {last.importedBy ?? "an admin"}, {new Date(last.importedAt).toLocaleString("en-ZA")}.
              </span>
            )}
          </>
        }
      />}
      {result && (
        <Notice>
          Imported {result.rows} diagnoses ({result.diagnosesAdded} new, {result.conditionsAdded} new conditions) and {result.medicineLines} medicine
          lines: {result.linked} linked, {result.suggested} to confirm, {result.unmatched} not in the catalogue
          {result.ignored ? `, ${result.ignored} ignored` : ""}. {result.linksAdded} new links.
        </Notice>
      )}
      {notice && <Notice tone={notice.tone}>{notice.text}</Notice>}
      {counts && (counts.linked > 0 || toReview > 0) && (
        <p className="text-[13px] text-text-secondary">
          Guideline lines: {counts.linked} linked · {counts.suggested} to confirm · {counts.unmatched} not in the catalogue · {counts.ignored} ignored
        </p>
      )}

      <div role="tablist" aria-label="Link medicine" className="flex gap-1 border-b border-border-subtle">
        {([["diagnoses", "Diagnoses"], ["review", `Guideline lines to review${toReview ? ` (${toReview})` : ""}`]] as const).map(([value, label]) => (
          <button
            key={value}
            type="button"
            role="tab"
            aria-selected={tab === value}
            onClick={() => setTab(value)}
            className={clsx(
              "-mb-px border-b-2 px-3.5 py-2 text-[13.5px] font-medium",
              tab === value ? "border-brand-500 text-brand-600" : "border-transparent text-text-secondary hover:text-text-primary",
            )}
          >
            {label}
          </button>
        ))}
      </div>
      {tab === "diagnoses" ? <DiagnosesTab canEdit={canEdit} onRefresh={refresh} /> : <ReviewTab canEdit={canEdit} onRefresh={refresh} />}
    </div>
  );
}

// ---------------------------------------------------------------- diagnoses

function DiagnosesTab({ canEdit, onRefresh }: { canEdit: boolean; onRefresh: () => void }) {
  const [q, setQ] = useState("");
  const [conditionId, setConditionId] = useState("");
  const [filter, setFilter] = useState<DiagnosisFilter>("ALL");
  const [page, setPage] = useState(0);
  const [open, setOpen] = useState<DiagnosisRow | null>(null);
  const [editing, setEditing] = useState<DiagnosisRow | "new" | null>(null);
  const conditions = useQuery({ queryKey: ["admin", "icd10", "condition-options"], queryFn: conditionOptions });
  const list = useQuery({
    queryKey: [...diagnosesKey, q, conditionId, filter, page],
    queryFn: () => listDiagnoses({ q, conditionId, filter, page }),
    placeholderData: keepPreviousData,
  });
  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-end gap-2">
        <SearchBox label="Search diagnoses" placeholder="Search by diagnosis or ICD-10 code" onSearch={(v) => { setQ(v); setPage(0); }} />
        <div className="w-full sm:w-56">
          <Select
            label="Condition"
            placeholder="All conditions"
            options={[{ value: "", label: "All conditions" }, ...(conditions.data ?? []).map((c) => ({ value: c.id, label: c.name }))]}
            value={conditionId}
            onChange={(e) => { setConditionId(e.target.value); setPage(0); }}
          />
        </div>
        <div className="w-full sm:w-48">
          <Select
            label="Show"
            options={[
              { value: "ALL", label: "All diagnoses" },
              { value: "LINKED", label: "With medicines" },
              { value: "NO_MEDICINES", label: "No medicines yet" },
              { value: "TO_REVIEW", label: "Lines to review" },
            ]}
            value={filter}
            onChange={(e) => { setFilter(e.target.value as DiagnosisFilter); setPage(0); }}
          />
        </div>
        {canEdit && (
          <Button onClick={() => setEditing("new")}>
            <Plus className="size-4" aria-hidden /> Add diagnosis
          </Button>
        )}
      </div>
      <div className="overflow-hidden rounded-xl border border-border-subtle">
        <div className="relative overflow-x-auto">
          <table className="w-full text-[13.5px]">
            <thead className="bg-surface-sunken text-left text-[12px] uppercase tracking-wide text-text-secondary">
              <tr>
                <th className="px-4 py-2.5 font-semibold">Condition</th>
                <th className="px-4 py-2.5 font-semibold">Diagnosis</th>
                <th className="px-4 py-2.5 font-semibold">Medicines</th>
                <th className="px-4 py-2.5"><span className="sr-only">Actions</span></th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border-subtle">
              {list.isLoading && <tr><td colSpan={4} className="px-4 py-6 text-center text-text-secondary">Loading…</td></tr>}
              {list.data?.items.length === 0 && <tr><td colSpan={4} className="px-4 py-6 text-center text-text-secondary">No diagnosis matches.</td></tr>}
              {(list.data?.items ?? []).map((d) => (
                <tr key={d.id}>
                  <td className="px-4 py-2.5 text-text-secondary">{d.conditionName ?? "—"}</td>
                  <td className="px-4 py-2.5">
                    <span className={d.active ? "text-text-primary" : "text-text-secondary line-through"}>{d.name}</span>
                    {d.code && <span className="ml-2 font-mono text-[12px] text-text-secondary">{d.code}</span>}
                  </td>
                  <td className="px-4 py-2.5 whitespace-nowrap">
                    {d.medicines}
                    {d.toReview > 0 && <span className="ml-2 rounded-full bg-warning-50 px-2 py-0.5 text-[11.5px] font-medium text-warning-600">{d.toReview} to review</span>}
                  </td>
                  <td className="px-4 py-2.5 text-right whitespace-nowrap">
                    <Button variant="secondary" onClick={() => setOpen(d)}>
                      <Pill className="size-4" aria-hidden /> Medicines
                    </Button>
                    {canEdit && (
                      <button type="button" aria-label={`Edit ${d.name}`} onClick={() => setEditing(d)} className="ml-1 rounded-md p-2 text-text-secondary hover:bg-surface-sunken hover:text-text-primary">
                        <Pencil className="size-3.5" aria-hidden />
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {list.data && <PaginationFooter page={list.data.page} size={list.data.size} totalItems={list.data.totalItems} hasMore={list.data.hasMore} onPageChange={setPage} />}
      </div>
      {open && <MedicinesDialog diagnosis={open} canEdit={canEdit} onClose={() => { setOpen(null); onRefresh(); }} />}
      {editing && (
        <DiagnosisDialog
          diagnosis={editing === "new" ? null : editing}
          conditions={conditions.data ?? []}
          onClose={() => setEditing(null)}
          onSaved={() => { setEditing(null); onRefresh(); }}
        />
      )}
    </div>
  );
}

function DiagnosisDialog({
  diagnosis,
  conditions,
  onClose,
  onSaved,
}: {
  diagnosis: DiagnosisRow | null;
  conditions: Array<{ id: string; name: string }>;
  onClose: () => void;
  onSaved: () => void;
}) {
  const [conditionId, setConditionId] = useState(diagnosis?.conditionId ?? "");
  const [name, setName] = useState(diagnosis?.name ?? "");
  const [code, setCode] = useState(diagnosis?.code ?? "");
  const [active, setActive] = useState(diagnosis?.active ?? true);
  const [error, setError] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: () =>
      diagnosis
        ? updateDiagnosis(diagnosis.id, { conditionId: conditionId || null, name, code, active })
        : createDiagnosis({ conditionId: conditionId || null, name, code }),
    onSuccess: onSaved,
    onError: (e) => setError(errorText(e, "Not saved.")),
  });
  function submit(e: FormEvent) {
    e.preventDefault();
    save.mutate();
  }
  return (
    <Modal
      open
      size="md"
      title={diagnosis ? `Edit ${diagnosis.name}` : "Add diagnosis"}
      onClose={onClose}
      dismissible={!save.isPending}
      footer={
        <div className="flex w-full justify-end gap-2">
          <Button variant="secondary" onClick={onClose}>Cancel</Button>
          <Button loading={save.isPending} disabled={!name.trim()} onClick={() => save.mutate()}>Save</Button>
        </div>
      }
    >
      <form onSubmit={submit} className="space-y-3">
        {error && <Notice tone="error">{error}</Notice>}
        <Select
          label="Condition"
          placeholder="Choose a condition"
          options={conditions.map((c) => ({ value: c.id, label: c.name }))}
          value={conditionId}
          onChange={(e) => setConditionId(e.target.value)}
        />
        <Input label="Diagnosis" value={name} maxLength={200} onChange={(e) => setName(e.target.value)} />
        <Input label="ICD-10 code (optional)" value={code} maxLength={10} placeholder="e.g. J03.9" onChange={(e) => setCode(e.target.value)} />
        {diagnosis && (
          <label className="flex items-center gap-2 text-[13.5px] text-text-primary">
            <input type="checkbox" checked={active} onChange={(e) => setActive(e.target.checked)} className="size-4 accent-brand-500" />
            Switched on (offered to clinicians)
          </label>
        )}
      </form>
    </Modal>
  );
}

function MedicinesDialog({ diagnosis, canEdit, onClose }: { diagnosis: DiagnosisRow; canEdit: boolean; onClose: () => void }) {
  const queryClient = useQueryClient();
  const key = ["admin", "icd10", "medicines", diagnosis.id];
  const data = useQuery({ queryKey: key, queryFn: () => diagnosisMedicines(diagnosis.id) });
  const [error, setError] = useState<string | null>(null);
  const [doneText, setDoneText] = useState<string | null>(null);
  const done = (fresh: unknown) => {
    queryClient.setQueryData(key, fresh);
    setError(null);
  };
  const link = useMutation({ mutationFn: (productId: string) => linkMedicine(diagnosis.id, productId), onSuccess: done, onError: (e) => setError(errorText(e, "Not linked.")) });
  const unlink = useMutation({ mutationFn: (productId: string) => unlinkMedicine(diagnosis.id, productId), onSuccess: done, onError: (e) => setError(errorText(e, "Not removed.")) });
  const busy = link.isPending || unlink.isPending;
  return (
    <Modal open size="lg" title={`Medicines for ${diagnosis.name}`} description={diagnosis.conditionName ?? undefined} onClose={onClose}>
      <div className="space-y-4">
        {error && <Notice tone="error">{error}</Notice>}
        {doneText && <Notice>{doneText}</Notice>}
        {canEdit && <ProductPicker disabled={busy} onPick={(p) => link.mutate(p.id)} />}
        <div>
          <p className="mb-1.5 text-[12px] font-semibold uppercase tracking-wide text-text-secondary">
            Linked medicines ({data.data?.links.length ?? 0})
          </p>
          {data.isLoading && <p className="text-[13px] text-text-secondary">Loading…</p>}
          {data.data?.links.length === 0 && <p className="text-[13px] text-text-secondary">No medicines linked yet.</p>}
          <ul className="divide-y divide-border-subtle rounded-xl border border-border-subtle">
            {(data.data?.links ?? []).map((l) => (
              <li key={l.product.id} className="flex items-center gap-3 px-3 py-2">
                <span className="min-w-0 flex-1">
                  <span className={clsx("block text-[13.5px]", l.product.active ? "text-text-primary" : "text-text-secondary line-through")}>{l.product.name}</span>
                  <span className="block font-mono text-[11.5px] text-text-secondary">
                    {l.product.code}
                    {l.product.atcCode ? ` · ${l.product.atcCode}` : ""} · {l.source === "STG" ? "from the guideline" : "added by hand"}
                  </span>
                </span>
                {canEdit && (
                  <button type="button" disabled={busy} aria-label={`Remove ${l.product.name}`} onClick={() => unlink.mutate(l.product.id)} className="rounded-md p-1.5 text-critical-600 hover:bg-critical-50">
                    <Trash2 className="size-4" aria-hidden />
                  </button>
                )}
              </li>
            ))}
          </ul>
        </div>
        {(data.data?.toReview.length ?? 0) > 0 && (
          <div>
            <p className="mb-1.5 text-[12px] font-semibold uppercase tracking-wide text-text-secondary">Guideline lines to review</p>
            <ul className="space-y-2">
              {data.data?.toReview.map((line) => (
                <ReviewLine key={line.id} line={line} canEdit={canEdit} onDone={(text) => { setError(null); setDoneText(text); void queryClient.invalidateQueries({ queryKey: key }); }} />
              ))}
            </ul>
          </div>
        )}
      </div>
    </Modal>
  );
}

// ------------------------------------------------------------------- review

function ReviewTab({ canEdit, onRefresh }: { canEdit: boolean; onRefresh: () => void }) {
  const [status, setStatus] = useState<LineStatusFilter>("TO_REVIEW");
  const [q, setQ] = useState("");
  const [page, setPage] = useState(0);
  const [done, setDone] = useState<string | null>(null);
  const list = useQuery({
    queryKey: ["admin", "icd10", "guideline-lines", status, q, page],
    queryFn: () => listGuidelineLines(status, q, page),
    placeholderData: keepPreviousData,
  });
  return (
    <div className="space-y-3">
      <p className="text-[13px] text-text-secondary">
        Guideline medicines that didn&apos;t match a Product Catalogue product exactly. Confirm the suggested product, choose
        another, or ignore the line. A decision applies to every diagnosis that names the medicine the same way.
      </p>
      <div className="flex flex-wrap items-end gap-2">
        <SearchBox label="Search guideline lines" placeholder="Search by diagnosis or medicine" onSearch={(v) => { setQ(v); setPage(0); }} />
        <div className="w-full sm:w-56">
          <Select
            label="Show"
            options={[
              { value: "TO_REVIEW", label: "To review" },
              { value: "SUGGESTED", label: "Close match found" },
              { value: "UNMATCHED", label: "Not in the catalogue" },
              { value: "IGNORED", label: "Ignored" },
              { value: "LINKED", label: "Linked" },
            ]}
            value={status}
            onChange={(e) => { setStatus(e.target.value as LineStatusFilter); setPage(0); }}
          />
        </div>
      </div>
      {done && <Notice>{done}</Notice>}
      {list.data?.items.length === 0 && (
        <p className="rounded-xl border border-dashed border-border-strong p-5 text-center text-[13.5px] text-text-secondary">Nothing here.</p>
      )}
      <ul className="space-y-2">
        {(list.data?.items ?? []).map((line) => (
          <ReviewLine key={line.id} line={line} canEdit={canEdit} showDiagnosis onDone={(text) => { setDone(text); void list.refetch(); onRefresh(); }} />
        ))}
      </ul>
      {list.data && (
        <div className="overflow-hidden rounded-xl border border-border-subtle">
          <PaginationFooter page={list.data.page} size={list.data.size} totalItems={list.data.totalItems} hasMore={list.data.hasMore} onPageChange={setPage} />
        </div>
      )}
    </div>
  );
}

// onDone gets what happened, for the list to show: the line itself may leave the list.
function ReviewLine({ line, canEdit, showDiagnosis, onDone }: { line: GuidelineLine; canEdit: boolean; showDiagnosis?: boolean; onDone: (text: string) => void }) {
  const [choosing, setChoosing] = useState(false);
  const [message, setMessage] = useState<{ tone: "info" | "error"; text: string } | null>(null);
  const resolve = useMutation({
    mutationFn: (body: { action: "LINK" | "IGNORE" | "REOPEN"; productId?: string }) =>
      resolveGuidelineLine(line.id, { ...body, sameText: body.action !== "REOPEN" }),
    onSuccess: (r, body) => {
      const what = body.action === "LINK" ? `Linked ${r.line.linked?.name ?? "the medicine"}` : body.action === "IGNORE" ? "Ignored" : "Reopened";
      setChoosing(false);
      setMessage(null);
      onDone(`${what}: “${line.medicationText}”${r.lines > 1 ? ` for ${r.lines} diagnoses` : ""}.`);
    },
    onError: (e) => setMessage({ tone: "error", text: errorText(e, "Not saved.") }),
  });
  const open = canEdit && (line.status === "SUGGESTED" || line.status === "UNMATCHED");
  return (
    <li className="rounded-xl border border-border-subtle p-3">
      {showDiagnosis && (
        <p className="text-[12px] text-text-secondary">
          {line.conditionText} · <span className="font-medium text-text-primary">{line.diagnosisName}</span>
        </p>
      )}
      <p className="text-[13.5px] text-text-primary">
        Guideline: {line.medicationText}
        {line.atcCode && <span className="ml-1 font-mono text-[12px] text-text-secondary">{line.atcCode}</span>}
      </p>
      {line.status === "SUGGESTED" && line.suggested && (
        <p className="mt-0.5 text-[13px] text-text-secondary">
          Closest catalogue product: <span className="text-text-primary">{line.suggested.name}</span> <span className="font-mono text-[11.5px]">{line.suggested.code}</span>
        </p>
      )}
      {line.status === "UNMATCHED" && <p className="mt-0.5 text-[13px] text-warning-600">Not in the Product Catalogue. Add the product to the catalogue, then link it here.</p>}
      {line.status === "LINKED" && line.linked && <p className="mt-0.5 text-[13px] text-success-600">Linked to {line.linked.name}</p>}
      {line.status === "IGNORED" && <p className="mt-0.5 text-[13px] text-text-secondary">Ignored</p>}
      {message && <div className="mt-2"><Notice tone={message.tone}>{message.text}</Notice></div>}
      <div className="mt-2 flex flex-wrap gap-2">
        {open && line.suggested && (
          <Button loading={resolve.isPending} onClick={() => resolve.mutate({ action: "LINK" })}>
            <Check className="size-4" aria-hidden /> Confirm
          </Button>
        )}
        {open && (
          <Button variant="secondary" onClick={() => setChoosing((v) => !v)}>
            {choosing ? "Close" : line.suggested ? "Choose another" : "Choose a product"}
          </Button>
        )}
        {open && (
          <Button variant="ghost" disabled={resolve.isPending} onClick={() => resolve.mutate({ action: "IGNORE" })}>
            <X className="size-4" aria-hidden /> Ignore
          </Button>
        )}
        {canEdit && line.status === "IGNORED" && (
          <Button variant="secondary" disabled={resolve.isPending} onClick={() => resolve.mutate({ action: "REOPEN" })}>
            Reopen
          </Button>
        )}
      </div>
      {choosing && (
        <div className="mt-3">
          <ProductPicker label="The catalogue product this line means" disabled={resolve.isPending} onPick={(p) => resolve.mutate({ action: "LINK", productId: p.id })} />
        </div>
      )}
    </li>
  );
}
