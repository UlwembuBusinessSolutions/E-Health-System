import { useState, type FormEvent } from "react";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Eye, Pencil, Plus } from "lucide-react";
import {
  allergiesKey,
  allergyImports,
  allergyMedicines,
  createAllergy,
  importAllergies,
  listAllergies,
  updateAllergy,
  type Allergy,
  type AllergyImportSummary,
} from "@/shared/api/referenceData";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Switch } from "@/shared/components/Switch";
import { Modal } from "@/pharmacy/components/Modal";
import { PaginationFooter } from "@/pharmacy/components/PaginationFooter";
import { ImportCard, Notice, SearchBox, errorText } from "./referenceUi";

// System Settings -> Allergies -> Allergy: the allergy list clinicians record
// against a patient. Codes are ATC codes ("J01C" penicillins), so an allergy
// covers every Product Catalogue medicine whose ATC code starts with it; that
// is what Generate Prescription warns about.
export function AllergiesSettingsSection({ canEdit = true }: { canEdit?: boolean }) {
  const queryClient = useQueryClient();
  const [q, setQ] = useState("");
  const [page, setPage] = useState(0);
  const [editing, setEditing] = useState<Allergy | "new" | null>(null);
  const [viewing, setViewing] = useState<Allergy | null>(null);
  const [result, setResult] = useState<AllergyImportSummary | null>(null);
  const [notice, setNotice] = useState<{ tone: "info" | "error"; text: string } | null>(null);
  const list = useQuery({ queryKey: [...allergiesKey, q, page], queryFn: () => listAllergies(q, page), placeholderData: keepPreviousData });
  const history = useQuery({ queryKey: [...allergiesKey, "imports"], queryFn: allergyImports, enabled: canEdit });
  const refresh = () => queryClient.invalidateQueries({ queryKey: allergiesKey });
  const runImport = useMutation({
    mutationFn: importAllergies,
    onSuccess: (s) => { setResult(s); setNotice(null); void refresh(); },
    onError: (e) => setNotice({ tone: "error", text: errorText(e, "The allergies weren't imported.") }),
  });
  const toggle = useMutation({
    mutationFn: (a: Allergy) => updateAllergy(a.id, { active: !a.active }),
    onSuccess: () => void refresh(),
    onError: (e) => setNotice({ tone: "error", text: errorText(e, "Not saved.") }),
  });
  const last = history.data?.[0];

  return (
    <div className="space-y-4">
      {canEdit && <ImportCard
        title="Import allergies"
        accept=".csv,.xlsx"
        busy={runImport.isPending}
        onImport={(f) => runImport.mutate(f)}
        description={
          <>
            A CSV or Excel file with the columns allergy_code and allergy_name. New codes are added; a code already here gets the
            name in the file. Nothing is deleted, so it is safe to import again.
            {last && <span className="mt-1 block">Last imported: {last.fileName} by {last.importedBy ?? "an admin"}, {new Date(last.importedAt).toLocaleString("en-ZA")}.</span>}
          </>
        }
      />}
      {result && (
        <Notice>
          Read {result.rows} rows: {result.added} added, {result.updated} renamed, {result.unchanged} already here
          {result.skipped ? `, ${result.skipped} skipped` : ""}.
          {result.problems.length > 0 && <span className="mt-1 block">{result.problems.slice(0, 5).join(" ")}</span>}
        </Notice>
      )}
      {notice && <Notice tone={notice.tone}>{notice.text}</Notice>}
      <div className="flex flex-wrap items-center gap-2">
        <SearchBox label="Search allergies" placeholder="Search by allergy name or code" onSearch={(v) => { setQ(v); setPage(0); }} />
        {canEdit && (
          <Button onClick={() => setEditing("new")}>
            <Plus className="size-4" aria-hidden /> Add allergy
          </Button>
        )}
      </div>
      <div className="overflow-hidden rounded-xl border border-border-subtle">
        <div className="relative overflow-x-auto">
          <table className="w-full text-[13.5px]">
            <thead className="bg-surface-sunken text-left text-[12px] uppercase tracking-wide text-text-secondary">
              <tr>
                <th className="px-4 py-2.5 font-semibold">Code</th>
                <th className="px-4 py-2.5 font-semibold">Allergy</th>
                <th className="px-4 py-2.5 font-semibold">Catalogue medicines</th>
                <th className="px-4 py-2.5 font-semibold">On</th>
                <th className="px-4 py-2.5"><span className="sr-only">Actions</span></th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border-subtle">
              {list.isLoading && <tr><td colSpan={5} className="px-4 py-6 text-center text-text-secondary">Loading…</td></tr>}
              {list.data?.items.length === 0 && (
                <tr><td colSpan={5} className="px-4 py-6 text-center text-text-secondary">{q ? "No allergy matches." : "No allergies yet. Import a list or add one."}</td></tr>
              )}
              {(list.data?.items ?? []).map((a) => (
                <tr key={a.id}>
                  <td className="px-4 py-2.5 font-mono text-[12.5px] text-text-primary">{a.code}</td>
                  <td className={`px-4 py-2.5 ${a.active ? "text-text-primary" : "text-text-secondary line-through"}`}>{a.name}</td>
                  <td className="px-4 py-2.5">
                    {a.medicines > 0 ? (
                      <button type="button" onClick={() => setViewing(a)} className="inline-flex items-center gap-1 text-brand-600 hover:underline">
                        <Eye className="size-3.5" aria-hidden /> {a.medicines}
                      </button>
                    ) : (
                      <span className="text-text-secondary">0</span>
                    )}
                  </td>
                  <td className="px-4 py-2.5">
                    <Switch label={`${a.name} switched on`} checked={a.active} disabled={!canEdit || toggle.isPending} onChange={() => toggle.mutate(a)} />
                  </td>
                  <td className="px-4 py-2.5 text-right">
                    {canEdit && (
                      <button type="button" aria-label={`Edit ${a.name}`} onClick={() => setEditing(a)} className="rounded-md p-1.5 text-text-secondary hover:bg-surface-sunken hover:text-text-primary">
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
      {editing && <AllergyDialog allergy={editing === "new" ? null : editing} onClose={() => setEditing(null)} onSaved={(a) => { setEditing(null); setNotice({ tone: "info", text: `${a.code} ${a.name} saved.` }); void refresh(); }} />}
      {viewing && <CoveredMedicines allergy={viewing} onClose={() => setViewing(null)} />}
    </div>
  );
}

function AllergyDialog({ allergy, onClose, onSaved }: { allergy: Allergy | null; onClose: () => void; onSaved: (a: Allergy) => void }) {
  const [code, setCode] = useState(allergy?.code ?? "");
  const [name, setName] = useState(allergy?.name ?? "");
  const [error, setError] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: () => (allergy ? updateAllergy(allergy.id, { code, name }) : createAllergy({ code, name })),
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
      title={allergy ? `Edit ${allergy.code}` : "Add allergy"}
      onClose={onClose}
      dismissible={!save.isPending}
      footer={
        <div className="flex w-full justify-end gap-2">
          <Button variant="secondary" onClick={onClose}>Cancel</Button>
          <Button loading={save.isPending} disabled={!code.trim() || !name.trim()} onClick={() => save.mutate()}>Save</Button>
        </div>
      }
    >
      <form onSubmit={submit} className="space-y-3">
        {error && <Notice tone="error">{error}</Notice>}
        <Input label="Allergy code" hint="The ATC code, e.g. J01C for penicillins, so it covers those medicines." value={code} maxLength={20} onChange={(e) => setCode(e.target.value)} />
        <Input label="Allergy name" value={name} maxLength={300} onChange={(e) => setName(e.target.value)} />
      </form>
    </Modal>
  );
}

function CoveredMedicines({ allergy, onClose }: { allergy: Allergy; onClose: () => void }) {
  const meds = useQuery({ queryKey: [...allergiesKey, "medicines", allergy.id], queryFn: () => allergyMedicines(allergy.id) });
  return (
    <Modal open size="lg" title={`${allergy.code} ${allergy.name}`} description="Product Catalogue medicines this allergy covers (their ATC code starts with it)." onClose={onClose}>
      {meds.isLoading && <p className="text-[13px] text-text-secondary">Loading…</p>}
      <ul className="divide-y divide-border-subtle rounded-xl border border-border-subtle">
        {(meds.data ?? []).map((p) => (
          <li key={p.id} className="flex flex-wrap items-baseline gap-x-2 px-3 py-2 text-[13.5px]">
            <span className="text-text-primary">{p.name}</span>
            <span className="font-mono text-[12px] text-text-secondary">{p.code} · {p.atcCode}</span>
          </li>
        ))}
      </ul>
    </Modal>
  );
}
