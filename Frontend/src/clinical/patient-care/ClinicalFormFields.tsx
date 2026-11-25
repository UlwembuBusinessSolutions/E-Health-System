import { useEffect, useState } from "react";
import clsx from "clsx";
import { Check, Plus, Search, Trash2, X } from "lucide-react";
import type { ClinicalForm, DiagnosisPick, FormAnswers, FormField, FormRow, FormValue } from "@/shared/api/patientCare";
import { MIN_DIAGNOSIS_SEARCH_LENGTH, searchDiagnoses, type DiagnosisOption } from "@/shared/api/diagnoses";
import { ChoiceChips } from "@/shared/components/ChoiceChips";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";

const YES_NO = [
  { value: "YES", label: "Yes" },
  { value: "NO", label: "No" },
];

// A field hidden by another answer (showWhen) isn't shown and keeps no answer.
export function isShown(field: FormField, answers: FormAnswers): boolean {
  return !field.showWhen || answers[field.showWhen.field] === field.showWhen.equals;
}

// The answers worth sending: shown fields only, blanks dropped.
export function cleanAnswers(form: ClinicalForm, answers: FormAnswers): FormAnswers {
  const clean: FormAnswers = {};
  for (const section of form.sections) {
    for (const field of section.fields) {
      const value = answers[field.key];
      if (!isShown(field, answers) || value === undefined || value === "") continue;
      if (field.type === "ROWS" && Array.isArray(value)) {
        const rows = (value as FormRow[])
          .map((row) => Object.fromEntries(Object.entries(row).filter(([, v]) => v !== "" && v !== undefined)))
          .filter((row) => Object.keys(row).length > 0);
        if (rows.length > 0) clean[field.key] = rows;
        continue;
      }
      if (Array.isArray(value) && value.length === 0) continue;
      clean[field.key] = value;
    }
  }
  return clean;
}

// The answers in words, section by section, for reading back (unanswered
// questions left out).
export function answerSummary(form: ClinicalForm, answers: FormAnswers): Array<{ title: string; items: Array<{ label: string; value: string }> }> {
  const text = (field: FormField, value: FormValue): string => {
    const label = (v: string) => field.options?.find((o) => o.value === v)?.label ?? (v === "YES" ? "Yes" : v === "NO" ? "No" : v);
    if (field.type === "DIAGNOSES" && Array.isArray(value)) {
      return (value as DiagnosisPick[]).map((d) => [d.code, d.name].filter(Boolean).join(" ")).join("; ");
    }
    if (field.type === "ROWS" && Array.isArray(value)) {
      return (value as FormRow[])
        .map((row) => (field.columns ?? []).filter((c) => row[c.key] !== undefined).map((c) => `${c.label}: ${text(c, row[c.key])}`).join("; "))
        .join("\n");
    }
    if (Array.isArray(value)) return (value as string[]).map(label).join(", ");
    if (field.type === "DATE" && typeof value === "string") return new Date(`${value}T00:00:00`).toLocaleDateString("en-GB");
    return typeof value === "string" ? label(value) : String(value);
  };
  return form.sections
    .map((section) => ({
      title: section.title,
      items: section.fields
        .filter((f) => answers[f.key] !== undefined && isShown(f, answers))
        .map((f) => ({ label: f.label, value: text(f, answers[f.key]) })),
    }))
    .filter((s) => s.items.length > 0);
}

// Draws a clinical form from its definition (ClinicalFormCatalog on the
// server), so a new form needs no new screen.
export function ClinicalFormFields({
  form,
  answers,
  onChange,
  disabled,
}: {
  form: ClinicalForm;
  answers: FormAnswers;
  onChange: (key: string, value: FormValue | undefined) => void;
  disabled?: boolean;
}) {
  return (
    <div className="flex flex-col gap-6">
      {form.sections.map((section) => (
        <section key={section.title} aria-label={section.title}>
          <h3 className="mb-3 text-[12px] font-semibold uppercase tracking-wide text-text-secondary">{section.title}</h3>
          <div className="grid gap-4 sm:grid-cols-2">
            {section.fields
              .filter((f) => isShown(f, answers))
              .map((field) => (
                <div key={field.key} className={clsx(wide(field) && "sm:col-span-2")}>
                  <FieldInput field={field} value={answers[field.key]} onChange={(v) => onChange(field.key, v)} disabled={disabled} />
                </div>
              ))}
          </div>
        </section>
      ))}
    </div>
  );
}

const wide = (f: FormField) =>
  f.type === "LONG_TEXT" || f.type === "MULTI" || f.type === "ROWS" || f.type === "DIAGNOSES" ||
  (f.type === "CHOICE" && f.display !== "SELECT" && (f.options?.length ?? 0) > 3);

// Today on this device, as yyyy-mm-dd (toISOString would give UTC's date).
const today = () => {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
};

function FieldInput({
  field,
  value,
  onChange,
  disabled,
}: {
  field: FormField;
  value: FormValue | undefined;
  onChange: (value: FormValue | undefined) => void;
  disabled?: boolean;
}) {
  const id = `cf-${field.key}`;
  switch (field.type) {
    case "ROWS":
      return <RowsInput field={field} rows={Array.isArray(value) ? (value as FormRow[]) : []} onChange={onChange} disabled={disabled} />;
    case "DIAGNOSES":
      return (
        <DiagnosesInput label={field.label} picked={Array.isArray(value) ? (value as DiagnosisPick[]) : []} onChange={onChange} disabled={disabled} />
      );
    case "YES_NO":
      return <ChoiceChips label={field.label} size="sm" options={YES_NO} value={(value as string) ?? ""} onChange={onChange} />;
    case "CHOICE":
      return field.display === "SELECT" ? (
        <Select
          label={field.label}
          placeholder="Select"
          options={field.options ?? []}
          value={(value as string) ?? ""}
          disabled={disabled}
          onChange={(e) => onChange(e.target.value || undefined)}
        />
      ) : (
        <ChoiceChips label={field.label} size="sm" options={field.options ?? []} value={(value as string) ?? ""} onChange={onChange} />
      );
    case "MULTI": {
      const chosen = Array.isArray(value) ? (value as string[]) : [];
      return (
        <fieldset>
          <legend className="mb-1.5 text-[13px] font-medium text-text-primary">
            {field.label} <span className="font-normal text-text-secondary">(choose any)</span>
          </legend>
          <div className="flex flex-wrap gap-2">
            {(field.options ?? []).map((o) => {
              const on = chosen.includes(o.value);
              return (
                <button
                  key={o.value}
                  type="button"
                  aria-pressed={on}
                  disabled={disabled}
                  onClick={() => onChange(on ? chosen.filter((x) => x !== o.value) : [...chosen, o.value])}
                  className={clsx(
                    "inline-flex min-h-9 items-center gap-1.5 rounded-full border px-3 py-1.5 text-[13px] font-medium transition-colors",
                    "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400 disabled:opacity-50",
                    on
                      ? "border-brand-500 bg-brand-500/10 text-text-primary"
                      : "border-border-strong bg-surface-raised text-text-secondary hover:bg-surface-sunken",
                  )}
                >
                  {on && <Check className="size-3.5 text-brand-600" aria-hidden />}
                  {o.label}
                </button>
              );
            })}
          </div>
        </fieldset>
      );
    }
    case "LONG_TEXT":
      return (
        <div className="flex flex-col gap-1.5">
          <label htmlFor={id} className="text-[13px] font-medium text-text-primary">
            {field.label}
          </label>
          <textarea
            id={id}
            rows={3}
            maxLength={4000}
            disabled={disabled}
            value={(value as string) ?? ""}
            onChange={(e) => onChange(e.target.value)}
            className="w-full rounded-lg border border-border-strong bg-surface-raised px-3 py-2 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
          />
        </div>
      );
    case "NUMBER":
    case "YEAR":
      return (
        <Input
          id={id}
          label={field.label}
          type="number"
          inputMode={field.decimals ? "decimal" : "numeric"}
          step={field.decimals ? 1 / 10 ** field.decimals : 1}
          min={field.type === "YEAR" ? 1900 : field.min}
          max={field.type === "YEAR" ? new Date().getFullYear() : field.max}
          disabled={disabled}
          value={value === undefined ? "" : String(value)}
          onChange={(e) => onChange(e.target.value === "" ? undefined : Number(e.target.value))}
        />
      );
    case "DATE":
      return (
        <Input
          id={id}
          label={field.label}
          type="date"
          max={field.allowFuture ? undefined : today()}
          disabled={disabled}
          value={(value as string) ?? ""}
          onChange={(e) => onChange(e.target.value || undefined)}
        />
      );
    default:
      return (
        <Input
          id={id}
          label={field.label}
          maxLength={200}
          disabled={disabled}
          value={(value as string) ?? ""}
          onChange={(e) => onChange(e.target.value)}
        />
      );
  }
}

// A table: one row per entry (a test requested and its result, say).
function RowsInput({
  field,
  rows,
  onChange,
  disabled,
}: {
  field: FormField;
  rows: FormRow[];
  onChange: (value: FormValue | undefined) => void;
  disabled?: boolean;
}) {
  const shown: FormRow[] = rows.length > 0 ? rows : [{}];
  const set = (index: number, key: string, value: FormValue | undefined) => {
    onChange(
      shown.map((row, i) => {
        if (i !== index) return row;
        const copy = { ...row };
        if (value === undefined || value === "") delete copy[key];
        else copy[key] = value as string | number;
        return copy;
      }),
    );
  };
  return (
    <fieldset>
      <legend className="mb-1.5 text-[13px] font-medium text-text-primary">{field.label}</legend>
      <ol className="flex flex-col gap-3">
        {shown.map((row, index) => (
          <li key={index} className="rounded-xl border border-border-subtle bg-surface-sunken/40 p-3">
            <div className="mb-2 flex items-center justify-between">
              <span className="text-[12px] font-semibold text-text-secondary">Entry {index + 1}</span>
              {shown.length > 1 && (
                <button
                  type="button"
                  disabled={disabled}
                  onClick={() => onChange(shown.filter((_, i) => i !== index))}
                  className="inline-flex items-center gap-1 rounded-md px-2 py-1 text-[12.5px] font-medium text-critical-600 hover:bg-critical-50"
                  aria-label={`Remove entry ${index + 1}`}
                >
                  <Trash2 className="size-3.5" aria-hidden /> Remove
                </button>
              )}
            </div>
            <div className="grid gap-3 sm:grid-cols-2">
              {(field.columns ?? []).map((column) => (
                <div key={column.key} className={clsx(column.type === "LONG_TEXT" && "sm:col-span-2")}>
                  <FieldInput
                    field={{ ...column, key: `${field.key}-${index}-${column.key}` }}
                    value={row[column.key]}
                    onChange={(v) => set(index, column.key, v)}
                    disabled={disabled}
                  />
                </div>
              ))}
            </div>
          </li>
        ))}
      </ol>
      <button
        type="button"
        disabled={disabled}
        onClick={() => onChange([...shown, {}])}
        className="mt-2 inline-flex items-center gap-1.5 rounded-lg px-2 py-1.5 text-[13px] font-medium text-brand-600 hover:bg-brand-500/10"
      >
        <Plus className="size-4" aria-hidden /> Add another
      </button>
    </fieldset>
  );
}

// Diagnoses chosen from the diagnosis catalogue (ICD-10 and the clinic's own).
function DiagnosesInput({
  label,
  picked,
  onChange,
  disabled,
}: {
  label: string;
  picked: DiagnosisPick[];
  onChange: (value: FormValue | undefined) => void;
  disabled?: boolean;
}) {
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<DiagnosisOption[]>([]);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    if (query.trim().length < MIN_DIAGNOSIS_SEARCH_LENGTH) {
      setResults([]);
      return;
    }
    let live = true;
    const timer = setTimeout(() => {
      searchDiagnoses(query)
        .then((items) => {
          if (!live) return;
          setResults(items.slice(0, 8));
          setFailed(false);
        })
        .catch(() => {
          if (live) setFailed(true);
        });
    }, 250);
    return () => {
      live = false;
      clearTimeout(timer);
    };
  }, [query]);
  const add = (d: DiagnosisOption) => {
    if (!picked.some((p) => p.diagnosisId === d.id)) onChange([...picked, { diagnosisId: d.id, code: d.code, name: d.name }]);
    setQuery("");
    setResults([]);
  };
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor="cf-diagnosis-search" className="text-[13px] font-medium text-text-primary">
        {label}
      </label>
      {picked.length > 0 && (
        <ul className="flex flex-wrap gap-2">
          {picked.map((d) => (
            <li
              key={d.diagnosisId}
              className="inline-flex items-center gap-1.5 rounded-full border border-brand-500 bg-brand-500/10 py-1 pl-3 pr-1.5 text-[13px] text-text-primary"
            >
              {d.code && <span className="font-mono text-[12px] text-text-secondary">{d.code}</span>}
              {d.name}
              <button
                type="button"
                disabled={disabled}
                onClick={() => onChange(picked.filter((p) => p.diagnosisId !== d.diagnosisId))}
                className="rounded-full p-0.5 hover:bg-surface-sunken"
                aria-label={`Remove ${d.name ?? "diagnosis"}`}
              >
                <X className="size-3.5" aria-hidden />
              </button>
            </li>
          ))}
        </ul>
      )}
      <div className="relative">
        <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-text-secondary" aria-hidden />
        <input
          id="cf-diagnosis-search"
          type="search"
          disabled={disabled}
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Search by condition or ICD-10 code"
          autoComplete="off"
          className="h-10 w-full rounded-lg border border-border-strong bg-surface-raised pl-9 pr-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
        />
      </div>
      {failed && <p className="text-[12.5px] text-critical-600">The diagnosis list couldn&apos;t be searched. Try again.</p>}
      {results.length > 0 && (
        <ul role="listbox" aria-label="Diagnoses found" className="max-h-56 overflow-y-auto rounded-lg border border-border-subtle bg-surface-raised shadow-card">
          {results.map((d) => (
            <li key={d.id}>
              <button
                type="button"
                role="option"
                aria-selected={picked.some((p) => p.diagnosisId === d.id)}
                onClick={() => add(d)}
                className="flex w-full items-baseline gap-2 px-3 py-2 text-left text-[13.5px] hover:bg-surface-sunken"
              >
                {d.code && <span className="w-14 shrink-0 font-mono text-[12px] text-text-secondary">{d.code}</span>}
                <span className="text-text-primary">{d.name}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
