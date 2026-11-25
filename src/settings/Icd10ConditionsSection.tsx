import { useState, type FormEvent } from "react";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Check, Pencil, Plus, X } from "lucide-react";
import { conditionsKey, createCondition, listConditions, updateCondition, type Condition } from "@/shared/api/referenceData";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Switch } from "@/shared/components/Switch";
import { PaginationFooter } from "@/pharmacy/components/PaginationFooter";
import { Notice, SearchBox, errorText } from "./referenceUi";

// System Settings -> ICD-10 -> Add Conditions: the groups diagnoses are filed
// under ("INFECTIONS AND RELATED", "SKIN"). Switched off rather than deleted,
// so diagnoses and old records keep their condition.
export function Icd10ConditionsSection({ canEdit = true }: { canEdit?: boolean }) {
  const queryClient = useQueryClient();
  const [q, setQ] = useState("");
  const [page, setPage] = useState(0);
  const [adding, setAdding] = useState(false);
  const [name, setName] = useState("");
  const [notice, setNotice] = useState<{ tone: "info" | "error"; text: string } | null>(null);
  const list = useQuery({
    queryKey: [...conditionsKey, q, page],
    queryFn: () => listConditions(q, page),
    placeholderData: keepPreviousData,
  });
  const refresh = () => queryClient.invalidateQueries({ queryKey: ["admin", "icd10"] });
  const create = useMutation({
    mutationFn: () => createCondition(name),
    onSuccess: (c) => {
      setNotice({ tone: "info", text: `${c.name} added.` });
      setName("");
      setAdding(false);
      void refresh();
    },
    onError: (e) => setNotice({ tone: "error", text: errorText(e, "The condition wasn't added.") }),
  });

  function submit(e: FormEvent) {
    e.preventDefault();
    if (name.trim()) create.mutate();
  }

  return (
    <div className="space-y-4">
      {notice && <Notice tone={notice.tone}>{notice.text}</Notice>}
      <div className="flex flex-wrap items-center gap-2">
        <SearchBox label="Search conditions" placeholder="Search conditions" onSearch={(v) => { setQ(v); setPage(0); }} />
        {canEdit && !adding && (
          <Button onClick={() => setAdding(true)}>
            <Plus className="size-4" aria-hidden /> Add condition
          </Button>
        )}
      </div>
      {adding && (
        <form onSubmit={submit} className="flex flex-wrap items-end gap-2 rounded-xl border border-border-subtle p-3">
          <div className="min-w-[240px] flex-1">
            <Input label="Condition name" value={name} maxLength={150} autoFocus onChange={(e) => setName(e.target.value)} />
          </div>
          <Button type="submit" loading={create.isPending} disabled={!name.trim()}>
            Save
          </Button>
          <Button variant="secondary" onClick={() => { setAdding(false); setName(""); }}>
            Cancel
          </Button>
        </form>
      )}
      <div className="overflow-hidden rounded-xl border border-border-subtle">
        <div className="relative overflow-x-auto">
          <table className="w-full text-[13.5px]">
            <thead className="bg-surface-sunken text-left text-[12px] uppercase tracking-wide text-text-secondary">
              <tr>
                <th className="px-4 py-2.5 font-semibold">Condition</th>
                <th className="px-4 py-2.5 font-semibold">Diagnoses</th>
                <th className="px-4 py-2.5 font-semibold">On</th>
                <th className="px-4 py-2.5"><span className="sr-only">Actions</span></th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border-subtle">
              {list.isLoading && (
                <tr><td colSpan={4} className="px-4 py-6 text-center text-text-secondary">Loading…</td></tr>
              )}
              {list.data?.items.length === 0 && (
                <tr><td colSpan={4} className="px-4 py-6 text-center text-text-secondary">{q ? "No condition matches." : "No conditions yet. Add one, or import the treatment guideline under Link medicine."}</td></tr>
              )}
              {(list.data?.items ?? []).map((c) => (
                <ConditionRow key={c.id} condition={c} canEdit={canEdit} onDone={(text, tone = "info") => { setNotice({ tone, text }); void refresh(); }} />
              ))}
            </tbody>
          </table>
        </div>
        {list.data && (
          <PaginationFooter page={list.data.page} size={list.data.size} totalItems={list.data.totalItems} hasMore={list.data.hasMore} onPageChange={setPage} />
        )}
      </div>
    </div>
  );
}

function ConditionRow({ condition, canEdit, onDone }: { condition: Condition; canEdit: boolean; onDone: (text: string, tone?: "info" | "error") => void }) {
  const [editing, setEditing] = useState(false);
  const [name, setName] = useState(condition.name);
  const save = useMutation({
    mutationFn: (body: { name?: string; active?: boolean }) => updateCondition(condition.id, body),
    onSuccess: (c) => {
      setEditing(false);
      onDone(`${c.name} saved.`);
    },
    onError: (e) => onDone(errorText(e, "Not saved."), "error"),
  });
  return (
    <tr>
      <td className="px-4 py-2.5">
        {editing ? (
          <form
            onSubmit={(e) => { e.preventDefault(); save.mutate({ name }); }}
            className="flex items-center gap-1.5"
          >
            <label className="sr-only" htmlFor={`cond-${condition.id}`}>Rename {condition.name}</label>
            <input
              id={`cond-${condition.id}`}
              value={name}
              maxLength={150}
              autoFocus
              onChange={(e) => setName(e.target.value)}
              className="h-9 min-w-0 flex-1 rounded-lg border border-border-strong bg-surface-raised px-2.5 text-[13.5px] text-text-primary outline-none focus:border-brand-400"
            />
            <button type="submit" aria-label="Save" className="rounded-md p-1.5 text-success-600 hover:bg-surface-sunken"><Check className="size-4" aria-hidden /></button>
            <button type="button" aria-label="Cancel" onClick={() => { setEditing(false); setName(condition.name); }} className="rounded-md p-1.5 text-text-secondary hover:bg-surface-sunken"><X className="size-4" aria-hidden /></button>
          </form>
        ) : (
          <span className={condition.active ? "text-text-primary" : "text-text-secondary line-through"}>{condition.name}</span>
        )}
      </td>
      <td className="px-4 py-2.5 text-text-secondary">{condition.diagnoses}</td>
      <td className="px-4 py-2.5">
        <Switch label={`${condition.name} switched on`} checked={condition.active} disabled={!canEdit || save.isPending} onChange={(active) => save.mutate({ active })} />
      </td>
      <td className="px-4 py-2.5 text-right">
        {canEdit && !editing && (
          <button type="button" aria-label={`Rename ${condition.name}`} onClick={() => setEditing(true)} className="rounded-md p-1.5 text-text-secondary hover:bg-surface-sunken hover:text-text-primary">
            <Pencil className="size-3.5" aria-hidden />
          </button>
        )}
      </td>
    </tr>
  );
}
