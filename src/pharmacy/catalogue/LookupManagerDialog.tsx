import { useMemo, useState, type FormEvent } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Pencil, Plus } from "lucide-react";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Switch } from "@/shared/components/Switch";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { Modal } from "@/pharmacy/components/Modal";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import {
  addCatalogueLookup,
  updateCatalogueLookup,
  type CatalogueListCode,
  type CatalogueLookup,
  type LookupAttributeField,
} from "@/shared/api/pharmacyCatalogue";
import type { CatalogueLookupsApi } from "./useCatalogueLookups";

interface LookupManagerDialogProps {
  /** The list being edited; null keeps the dialog closed. */
  list: CatalogueListCode | null;
  lookups: CatalogueLookupsApi;
  onClose: () => void;
  /** Called with a newly added choice, so the form that opened the dialog can select it. */
  onAdded?: (list: CatalogueListCode, item: CatalogueLookup) => void;
}

interface Draft {
  label: string;
  code: string;
  description: string;
  attributes: Record<string, string>;
}

const EMPTY: Draft = { label: "", code: "", description: "", attributes: {} };
const draftOf = (item: CatalogueLookup): Draft => ({ label: item.label, code: item.code ?? "", description: item.description ?? "", attributes: { ...item.attributes } });

// One dropdown list ("sub-list"): add a choice with the list's extra columns,
// change it, or switch it off. Nothing is ever deleted, so products keep the
// choice they were given.
export function LookupManagerDialog({ list, lookups, onClose, onAdded }: LookupManagerDialogProps) {
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const [draft, setDraft] = useState<Draft>(EMPTY);
  const [filter, setFilter] = useState("");
  const [editing, setEditing] = useState<{ id: string; draft: Draft } | null>(null);

  const meta = lookups.lists.find((l) => l.code === list);
  const title = meta?.title ?? "";
  const fields = meta?.attributeFields ?? [];
  const items = list ? lookups.items(list) : [];
  const shown = useMemo(() => {
    const words = filter.toLowerCase().split(/\s+/).filter(Boolean);
    return items.filter((item) => words.every((w) => `${item.label} ${item.code ?? ""} ${item.description ?? ""}`.toLowerCase().includes(w)));
  }, [items, filter]);

  // The whole catalogue is refreshed: lists feed every select, and the
  // product list shows their labels.
  const refresh = () => queryClient.invalidateQueries({ queryKey: pharmacyKeys.catalogue.all });

  const add = useMutation({
    mutationFn: ({ forList, value }: { forList: CatalogueListCode; value: Draft }) =>
      addCatalogueLookup(forList, { label: value.label, code: value.code.trim() || null, description: value.description.trim() || null, attributes: value.attributes }),
    onSuccess: async (item, { forList }) => {
      await refresh();
      setDraft(EMPTY);
      showToast(`${item.label} added to ${title}.`, "success");
      onAdded?.(forList, item);
    },
    onError: (error) => showToast(describeError(error), "error"),
  });

  const update = useMutation({
    mutationFn: ({ id, value, active }: { id: string; value: Draft; active: boolean }) =>
      updateCatalogueLookup(id, { label: value.label, code: value.code.trim() || null, description: value.description.trim() || null, attributes: value.attributes, active }),
    onSuccess: async () => {
      await refresh();
      setEditing(null);
    },
    onError: (error) => showToast(describeError(error), "error"),
  });

  const busy = add.isPending || update.isPending;

  function close() {
    if (busy) return;
    setDraft(EMPTY);
    setFilter("");
    setEditing(null);
    onClose();
  }

  function submitNew(event: FormEvent) {
    event.preventDefault();
    if (list && draft.label.trim()) add.mutate({ forList: list, value: draft });
  }

  return (
    <Modal
      open={list !== null}
      size="lg"
      title={title}
      description="These are the choices in this dropdown. Switch one off to stop it being offered; products that use it keep it."
      onClose={close}
      dismissible={!busy}
      footer={<Button variant="secondary" onClick={close} disabled={busy}>Done</Button>}
    >
      <form onSubmit={submitNew} className="mb-4 rounded-lg border border-border-subtle p-3">
        <ItemFields draft={draft} onChange={setDraft} fields={fields} lookups={lookups} nameLabel="New choice" />
        <div className="mt-3 flex justify-end">
          <Button type="submit" icon={<Plus className="size-4" aria-hidden />} loading={add.isPending} disabled={!draft.label.trim() || busy}>
            Add
          </Button>
        </div>
      </form>

      {items.length > 8 && (
        <div className="mb-3">
          <Input label={`Find in ${title}`} value={filter} onChange={(e) => setFilter(e.target.value)} placeholder="Type to filter…" />
        </div>
      )}

      {items.length === 0 ? (
        <p className="rounded-lg bg-surface-sunken px-4 py-6 text-center text-[13.5px] text-text-secondary">This list is empty. Add its first choice above.</p>
      ) : (
        <ul className="max-h-[22rem] divide-y divide-border-subtle overflow-auto rounded-lg border border-border-subtle" aria-label={title}>
          {shown.map((item) => (
            <li key={item.id} className="px-3.5 py-2">
              {editing?.id === item.id ? (
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    if (editing.draft.label.trim()) update.mutate({ id: item.id, value: editing.draft, active: item.active });
                  }}
                >
                  <ItemFields draft={editing.draft} onChange={(d) => setEditing({ id: item.id, draft: d })} fields={fields} lookups={lookups} nameLabel="Name" />
                  <div className="mt-3 flex justify-end gap-2">
                    <Button variant="secondary" onClick={() => setEditing(null)} disabled={update.isPending}>Cancel</Button>
                    <Button type="submit" loading={update.isPending} disabled={!editing.draft.label.trim()}>Save</Button>
                  </div>
                </form>
              ) : (
                <div className="flex min-h-10 items-center gap-3">
                  <span className="min-w-0 flex-1">
                    <span className={item.active ? "block truncate text-[14px] text-text-primary" : "block truncate text-[14px] text-text-secondary line-through"}>
                      {item.label}
                      {item.code && <span className="ml-2 font-mono text-[12px] text-text-secondary">{item.code}</span>}
                    </span>
                    <AttributeSummary item={item} fields={fields} lookups={lookups} />
                  </span>
                  <button
                    type="button"
                    aria-label={`Change ${item.label}`}
                    title="Change"
                    disabled={busy}
                    onClick={() => setEditing({ id: item.id, draft: draftOf(item) })}
                    className="grid size-9 shrink-0 place-items-center rounded-md text-text-secondary hover:bg-surface-sunken hover:text-text-primary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400 disabled:opacity-50"
                  >
                    <Pencil className="size-4" aria-hidden />
                  </button>
                  <Switch
                    label={`${item.label} is offered`}
                    checked={item.active}
                    disabled={busy}
                    onChange={(active) => update.mutate({ id: item.id, value: draftOf(item), active })}
                  />
                </div>
              )}
            </li>
          ))}
          {shown.length === 0 && <li className="px-3.5 py-4 text-[13.5px] text-text-secondary">Nothing matches "{filter}".</li>}
        </ul>
      )}
    </Modal>
  );
}

// Name, code, description and the list's own extra columns.
function ItemFields({ draft, onChange, fields, lookups, nameLabel }: {
  draft: Draft;
  onChange: (draft: Draft) => void;
  fields: LookupAttributeField[];
  lookups: CatalogueLookupsApi;
  nameLabel: string;
}) {
  const setAttribute = (key: string, value: string) => onChange({ ...draft, attributes: { ...draft.attributes, [key]: value } });
  return (
    <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
      <Input label={nameLabel} value={draft.label} maxLength={200} onChange={(e) => onChange({ ...draft, label: e.target.value })} />
      <Input label="Code (optional)" value={draft.code} maxLength={60} onChange={(e) => onChange({ ...draft, code: e.target.value })} />
      {fields.map((field) => {
        const value = draft.attributes[field.key] ?? "";
        if (field.type === "YES_NO" || field.type === "LIST") {
          const options = field.type === "YES_NO"
            ? [{ value: "Yes", label: "Yes" }, { value: "No", label: "No" }]
            : lookups.items(field.list!).filter((i) => i.active || i.id === value).map((i) => ({ value: i.id, label: i.label }));
          return (
            <label key={field.key} className="flex flex-col gap-1.5 text-[13px] font-medium text-text-primary">
              {field.label}
              <select
                value={value}
                onChange={(e) => setAttribute(field.key, e.target.value)}
                className="h-11 rounded-lg border border-border-strong bg-surface-raised px-3 text-[15px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
              >
                <option value="">Not set</option>
                {options.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
              </select>
            </label>
          );
        }
        return (
          <Input
            key={field.key}
            label={field.label}
            value={value}
            maxLength={100}
            inputMode={field.type === "NUMBER" ? "decimal" : undefined}
            onChange={(e) => setAttribute(field.key, e.target.value)}
          />
        );
      })}
      <div className="sm:col-span-2">
        <Input label="Description (optional)" value={draft.description} maxLength={300} onChange={(e) => onChange({ ...draft, description: e.target.value })} />
      </div>
    </div>
  );
}

function AttributeSummary({ item, fields, lookups }: { item: CatalogueLookup; fields: LookupAttributeField[]; lookups: CatalogueLookupsApi }) {
  const parts = fields
    .map((field) => {
      const value = item.attributes[field.key];
      if (!value) return null;
      return `${field.label}: ${field.type === "LIST" ? (lookups.label(field.list!, value) ?? "?") : value}`;
    })
    .filter(Boolean);
  if (item.description) parts.push(item.description);
  return parts.length ? <span className="mt-0.5 block truncate text-[12px] text-text-secondary">{parts.join(" · ")}</span> : null;
}
