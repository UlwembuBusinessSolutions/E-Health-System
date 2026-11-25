import { useEffect, useId, useMemo, useRef, useState } from "react";
import clsx from "clsx";
import { Check, ChevronDown, Search } from "lucide-react";

export interface SearchOption {
  value: string;
  label: string;
  // A second line, also searched (a role, a code).
  detail?: string | null;
}

// A select you can type into to filter, for lists too long to scroll (the
// clinicians of a busy clinic). Same look as Select; keyboard: arrows move,
// Enter chooses, Escape closes. Every word typed must appear in the option's
// label or detail, in any order ("nurse sip" finds "Sipho Mahlangu, Nurse").
export function SearchSelect({
  label,
  options,
  value,
  onChange,
  placeholder = "Search…",
  hint,
  error,
  disabled,
  required,
  emptyText = "Nothing matches.",
  clearLabel,
}: {
  label: string;
  options: SearchOption[];
  value: string;
  onChange: (value: string) => void;
  placeholder?: string;
  hint?: string;
  error?: string;
  disabled?: boolean;
  required?: boolean;
  emptyText?: string;
  // When given, a first option with this label clears the choice (value "").
  clearLabel?: string;
}) {
  const id = useId();
  const containerRef = useRef<HTMLDivElement>(null);
  const [query, setQuery] = useState("");
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const selected = options.find((o) => o.value === value);

  // Shows the chosen option whenever the list is closed, like a native select.
  useEffect(() => {
    if (!open) setQuery(selected?.label ?? "");
  }, [open, selected?.label]);

  const filtered = useMemo(() => {
    const words = query.trim().toLowerCase().split(/\s+/).filter(Boolean);
    const matches = options.filter((o) => {
      const text = `${o.label} ${o.detail ?? ""}`.toLowerCase();
      return words.every((w) => text.includes(w));
    });
    // The clear choice only shows before typing, so Enter after a search
    // picks the first match rather than clearing.
    return clearLabel && value && words.length === 0 ? [{ value: "", label: clearLabel }, ...matches] : matches;
  }, [options, query, clearLabel, value]);

  useEffect(() => {
    if (open) document.getElementById(`${id}-option-${active}`)?.scrollIntoView({ block: "nearest" });
  }, [open, active, id]);

  function openList() {
    setOpen(true);
    setQuery("");
    // The clear choice sits first while nothing is typed, so the chosen
    // option is one further down.
    const offset = clearLabel && value ? 1 : 0;
    setActive(Math.max(0, options.findIndex((o) => o.value === value)) + offset);
  }

  function choose(option: SearchOption) {
    setOpen(false);
    if (option.value !== value) onChange(option.value);
  }

  const describedBy = error ? `${id}-error` : hint ? `${id}-hint` : undefined;
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <label htmlFor={id} className="text-[13px] font-medium text-text-primary">
        {label}
        {required && <span className="text-danger-500"> *</span>}
      </label>
      <div ref={containerRef} className="relative">
        <Search className="pointer-events-none absolute left-3.5 top-1/2 size-4 -translate-y-1/2 text-text-secondary" aria-hidden />
        <input
          id={id}
          role="combobox"
          aria-expanded={open}
          aria-controls={`${id}-listbox`}
          aria-autocomplete="list"
          aria-invalid={!!error}
          aria-describedby={describedBy}
          aria-activedescendant={open && filtered[active] ? `${id}-option-${active}` : undefined}
          autoComplete="off"
          disabled={disabled}
          value={query}
          placeholder={placeholder}
          onFocus={openList}
          onClick={() => !open && openList()}
          onChange={(e) => {
            setQuery(e.target.value);
            setOpen(true);
            setActive(0);
          }}
          onKeyDown={(e) => {
            if (e.key === "ArrowDown") {
              e.preventDefault();
              if (!open) openList();
              else setActive((i) => Math.min(i + 1, Math.max(0, filtered.length - 1)));
            } else if (e.key === "ArrowUp") {
              e.preventDefault();
              setActive((i) => Math.max(i - 1, 0));
            } else if (e.key === "Enter") {
              e.preventDefault();
              if (open && filtered[active]) choose(filtered[active]);
              else if (!open) openList();
            } else if (e.key === "Escape") {
              setOpen(false);
            }
          }}
          onBlur={() => setOpen(false)}
          className={clsx(
            "h-11 w-full rounded-lg border bg-surface-raised pl-10 pr-10 text-[15px] text-text-primary outline-none transition-colors duration-150",
            "placeholder:text-text-secondary focus:border-brand-400 focus:ring-2 focus:ring-brand-100 disabled:cursor-not-allowed disabled:opacity-60",
            error ? "border-danger-500" : "border-border-strong",
          )}
        />
        <ChevronDown
          className={clsx(
            "pointer-events-none absolute right-3.5 top-1/2 size-4 -translate-y-1/2 text-text-secondary transition-transform",
            open && "rotate-180",
          )}
          aria-hidden
        />
        {open && (
          <ul
            id={`${id}-listbox`}
            role="listbox"
            aria-label={label}
            className="absolute z-30 mt-1.5 max-h-72 w-full overflow-auto rounded-xl border border-border-subtle bg-surface-raised py-1.5 shadow-card"
          >
            {filtered.length === 0 ? (
              <li className="px-3.5 py-2.5 text-[13.5px] text-text-secondary">{emptyText}</li>
            ) : (
              filtered.map((o, i) => (
                <li
                  key={o.value || "clear"}
                  id={`${id}-option-${i}`}
                  role="option"
                  aria-selected={o.value === value}
                  onMouseDown={(e) => e.preventDefault()}
                  onClick={() => choose(o)}
                  onMouseEnter={() => setActive(i)}
                  className={clsx(
                    "flex cursor-pointer items-center gap-2.5 px-3.5 py-2.5 text-[13.5px]",
                    i === active ? "bg-brand-50 text-brand-700" : "text-text-primary",
                    !o.value && "border-b border-border-subtle italic text-text-secondary",
                  )}
                >
                  <span className="min-w-0 flex-1">
                    <span className="block font-medium">{o.label}</span>
                    {o.detail && <span className="block text-[12px] text-text-secondary">{o.detail}</span>}
                  </span>
                  {o.value && o.value === value && <Check className="size-4 shrink-0 text-brand-600" aria-hidden />}
                </li>
              ))
            )}
          </ul>
        )}
      </div>
      {error ? (
        <p id={`${id}-error`} className="text-[13px] text-danger-500">
          {error}
        </p>
      ) : hint ? (
        <p id={`${id}-hint`} className="text-[12px] text-text-secondary">
          {hint}
        </p>
      ) : null}
    </div>
  );
}
