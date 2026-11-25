import { useMemo } from "react";
import { SearchSelect } from "@/shared/components/SearchSelect";
import type { CatalogueListCode } from "@/shared/api/pharmacyCatalogue";
import type { CatalogueLookupsApi } from "./useCatalogueLookups";

interface LookupFieldProps {
  list: CatalogueListCode;
  label: string;
  value: string;
  onChange: (id: string) => void;
  lookups: CatalogueLookupsApi;
  /** Opens the list's manager; left out for people who may only look. */
  onManage?: (list: CatalogueListCode) => void;
  hint?: string;
  error?: string;
  disabled?: boolean;
}

// A catalogue dropdown: type to find a choice, and "Edit list" opens the
// list's manager so a missing choice can be added without leaving the form.
// A choice that was later switched off still shows on the product using it.
export function LookupField({ list, label, value, onChange, lookups, onManage, hint, error, disabled }: LookupFieldProps) {
  const all = lookups.items(list);
  const options = useMemo(
    () =>
      all
        .filter((item) => item.active || item.id === value)
        .map((item) => ({
          value: item.id,
          label: item.active ? item.label : `${item.label} (switched off)`,
          detail: item.code ?? item.description,
        })),
    [all, value],
  );

  return (
    <div className="relative">
      <SearchSelect
        label={label}
        options={options}
        value={value}
        onChange={onChange}
        placeholder={options.length === 0 ? "No choices yet" : "Search or choose…"}
        emptyText={onManage ? "Nothing matches. Use Edit list to add it." : "Nothing matches."}
        clearLabel="None"
        hint={hint}
        error={error}
        disabled={disabled}
      />
      {onManage && !disabled && (
        <button
          type="button"
          onClick={() => onManage(list)}
          className="absolute right-0 top-0 rounded text-[12px] font-medium text-brand-600 hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
          aria-label={`Edit the ${label} list`}
        >
          Edit list
        </button>
      )}
    </div>
  );
}
