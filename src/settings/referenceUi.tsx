import { useEffect, useRef, useState, type ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { Search, Upload } from "lucide-react";
import { ApiError } from "@/shared/api/client";
import { searchCatalogueProducts, type CatalogueProduct } from "@/shared/api/referenceData";
import { Button } from "@/shared/components/Button";

// Small pieces shared by Settings -> ICD-10 and Allergies.

export const errorText = (e: unknown, fallback: string) => (e instanceof ApiError ? e.message : fallback);

// A search box that waits for typing to pause before searching.
export function SearchBox({ label, placeholder, onSearch }: { label: string; placeholder: string; onSearch: (q: string) => void }) {
  const [value, setValue] = useState("");
  const latest = useRef(onSearch);
  latest.current = onSearch;
  useEffect(() => {
    const t = setTimeout(() => latest.current(value.trim()), 300);
    return () => clearTimeout(t);
  }, [value]);
  return (
    <div className="relative min-w-0 flex-1">
      <label className="sr-only" htmlFor={`search-${label}`}>
        {label}
      </label>
      <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-text-secondary" aria-hidden />
      <input
        id={`search-${label}`}
        type="search"
        value={value}
        placeholder={placeholder}
        onChange={(e) => setValue(e.target.value)}
        className="h-10 w-full rounded-lg border border-border-strong bg-surface-raised pl-9 pr-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
      />
    </div>
  );
}

export function Notice({ tone = "info", children }: { tone?: "info" | "error"; children: ReactNode }) {
  return (
    <p
      role={tone === "error" ? "alert" : "status"}
      className={
        tone === "error"
          ? "rounded-lg border border-critical-500/40 bg-critical-50 px-3 py-2 text-[13px] text-critical-600"
          : "rounded-lg bg-brand-50 px-3 py-2 text-[13px] text-text-primary"
      }
    >
      {children}
    </p>
  );
}

// Choose a spreadsheet and import it.
export function ImportCard({
  title,
  description,
  accept,
  busy,
  onImport,
}: {
  title: string;
  description: ReactNode;
  accept: string;
  busy: boolean;
  onImport: (file: File) => void;
}) {
  const [file, setFile] = useState<File | null>(null);
  const input = useRef<HTMLInputElement>(null);
  return (
    <div className="rounded-xl border border-border-subtle bg-surface-sunken/40 p-4">
      <p className="text-[14px] font-semibold text-text-primary">{title}</p>
      <div className="mt-1 text-[13px] text-text-secondary">{description}</div>
      <div className="mt-3 flex flex-wrap items-center gap-2">
        <input
          ref={input}
          type="file"
          accept={accept}
          aria-label={title}
          onChange={(e) => setFile(e.target.files?.[0] ?? null)}
          className="max-w-full text-[13px] text-text-primary file:mr-3 file:rounded-lg file:border file:border-border-strong file:bg-surface-raised file:px-3 file:py-1.5 file:text-[13px] file:font-medium file:text-text-primary"
        />
        <Button
          loading={busy}
          disabled={!file}
          onClick={() => {
            if (file) onImport(file);
            setFile(null);
            if (input.current) input.current.value = "";
          }}
        >
          <Upload className="size-4" aria-hidden /> Import
        </Button>
      </div>
    </div>
  );
}

// Search the Product Catalogue and pick a product (only catalogue products can be linked).
export function ProductPicker({ onPick, disabled, label = "Add a medicine from the Product Catalogue" }: {
  onPick: (product: CatalogueProduct) => void;
  disabled?: boolean;
  label?: string;
}) {
  const [q, setQ] = useState("");
  const [debounced, setDebounced] = useState("");
  useEffect(() => {
    const t = setTimeout(() => setDebounced(q.trim()), 250);
    return () => clearTimeout(t);
  }, [q]);
  const results = useQuery({
    queryKey: ["admin", "icd10", "products", debounced],
    queryFn: () => searchCatalogueProducts(debounced),
    enabled: debounced.length >= 2,
  });
  return (
    <div>
      <label htmlFor="product-picker" className="text-[13px] font-medium text-text-primary">
        {label}
      </label>
      <div className="relative mt-1">
        <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-text-secondary" aria-hidden />
        <input
          id="product-picker"
          type="search"
          value={q}
          disabled={disabled}
          onChange={(e) => setQ(e.target.value)}
          placeholder="Name, product code or ATC code"
          autoComplete="off"
          className="h-10 w-full rounded-lg border border-border-strong bg-surface-raised pl-9 pr-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
        />
      </div>
      {debounced.length >= 2 && (
        <ul role="listbox" aria-label="Catalogue products" className="mt-1 max-h-60 overflow-y-auto rounded-lg border border-border-subtle bg-surface-raised">
          {results.isLoading && <li className="px-3 py-2 text-[13px] text-text-secondary">Searching…</li>}
          {results.data?.length === 0 && <li className="px-3 py-2 text-[13px] text-text-secondary">No catalogue product matches.</li>}
          {(results.data ?? []).map((p) => (
            <li key={p.id}>
              <button
                type="button"
                role="option"
                aria-selected={false}
                onClick={() => {
                  onPick(p);
                  setQ("");
                }}
                className="flex w-full flex-wrap items-baseline gap-x-2 px-3 py-2 text-left text-[13.5px] hover:bg-surface-sunken"
              >
                <span className="text-text-primary">{p.name}</span>
                <span className="font-mono text-[12px] text-text-secondary">
                  {p.code}
                  {p.atcCode ? ` · ${p.atcCode}` : ""}
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

export function StatusChip({ on }: { on: boolean }) {
  return (
    <span className={`rounded-full px-2 py-0.5 text-[11.5px] font-medium ${on ? "bg-success-50 text-success-600" : "bg-surface-sunken text-text-secondary"}`}>
      {on ? "On" : "Off"}
    </span>
  );
}
