import type { ReactNode } from "react";
import clsx from "clsx";

// Form building blocks shared by the pharmacy's editors (product catalogue,
// suppliers): a titled section in a responsive grid, a yes/no checkbox with
// a line of explanation, and one-of-a-few chips.

export function Section({ title, description, children }: { title: string; description?: string; children: ReactNode }) {
  return (
    <section className="border-t border-border-subtle pt-5 first:border-t-0 first:pt-0">
      <h3 className="text-[14px] font-semibold text-text-primary">{title}</h3>
      {description && <p className="mt-0.5 text-[13px] text-text-secondary">{description}</p>}
      <div className="mt-4 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">{children}</div>
    </section>
  );
}

/** A yes/no flag, as a checkbox with a line of explanation. */
export function CheckField({ label, hint, checked, onChange }: { label: string; hint?: string; checked: boolean; onChange: (checked: boolean) => void }) {
  return (
    <label className="flex cursor-pointer items-start gap-3 rounded-lg border border-border-subtle px-3.5 py-3 hover:bg-surface-sunken has-[:checked]:border-brand-300 has-[:checked]:bg-brand-50/40">
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} className="mt-0.5 size-4 shrink-0 accent-brand-500" />
      <span>
        <span className="block text-[13.5px] font-medium text-text-primary">{label}</span>
        {hint && <span className="mt-0.5 block text-[12.5px] text-text-secondary">{hint}</span>}
      </span>
    </label>
  );
}

/** One-of-a-few choices as chips, with "None" to clear (radio buttons in Tshwane). */
export function ChoiceField<T extends string>({ label, value, options, onChange, allowNone = true, wide, hint, error }: {
  label: string;
  value: T | "";
  options: Array<{ value: T; label: string }>;
  onChange: (value: T | "") => void;
  allowNone?: boolean;
  wide?: boolean;
  hint?: string;
  error?: string;
}) {
  const all: Array<{ value: T | ""; label: string }> = allowNone ? [...options, { value: "", label: "None" }] : options;
  return (
    <fieldset className={clsx("flex flex-col gap-1.5", wide && "sm:col-span-2 lg:col-span-3")}>
      <legend className="mb-1.5 text-[13px] font-medium text-text-primary">{label}</legend>
      <div role="radiogroup" aria-label={label} aria-invalid={!!error} className="flex flex-wrap gap-2">
        {all.map((option) => {
          const selected = option.value === value;
          return (
            <button
              key={option.value || "none"}
              type="button"
              role="radio"
              aria-checked={selected}
              onClick={() => onChange(option.value)}
              className={clsx(
                "min-h-10 rounded-lg border px-3.5 text-[13.5px] font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                selected ? "border-brand-500 bg-brand-50 text-brand-700" : "border-border-strong bg-surface-raised text-text-primary hover:bg-surface-sunken",
                option.value === "" && !selected && "text-text-secondary",
              )}
            >
              {option.label}
            </button>
          );
        })}
      </div>
      {error ? <p className="text-[13px] text-danger-500">{error}</p> : hint ? <p className="text-[12.5px] text-text-secondary">{hint}</p> : null}
    </fieldset>
  );
}
