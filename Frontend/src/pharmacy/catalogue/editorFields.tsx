import clsx from "clsx";
import { Input } from "@/shared/components/Input";
import type { CatalogueListCode } from "@/shared/api/pharmacyCatalogue";
import type { FormErrors, ProductForm, SetField } from "./catalogueRules";
import type { CatalogueLookupsApi } from "./useCatalogueLookups";

/** What every editor tab is handed. */
export interface TabProps {
  form: ProductForm;
  set: SetField;
  errors: FormErrors;
  lookups: CatalogueLookupsApi;
  /** Opens a list manager; a choice added there is put into `field`. */
  manage: (list: CatalogueListCode, field?: keyof ProductForm) => void;
  /** Props for a LookupField bound to one form field, with "Edit list" wired up. */
  lookup: (list: CatalogueListCode, field: LookupFieldKey, label: string) => {
    list: CatalogueListCode;
    label: string;
    value: string;
    onChange: (id: string) => void;
    lookups: CatalogueLookupsApi;
    onManage: () => void;
    error?: string;
  };
}

/** The form fields that hold one lookup id. */
export type LookupFieldKey = {
  [K in keyof ProductForm]: ProductForm[K] extends string ? (K extends `${string}Id` ? K : never) : never;
}[keyof ProductForm];

/** A text input bound to one form field. */
export function TextField({ field, label, form, set, errors, hint, maxLength, inputMode, prefix, required, disabled, wide, list }: {
  field: keyof ProductForm;
  label: string;
  form: ProductForm;
  set: SetField;
  errors: FormErrors;
  hint?: string;
  maxLength?: number;
  inputMode?: "decimal" | "numeric" | "text";
  prefix?: string;
  required?: boolean;
  disabled?: boolean;
  /** Span the whole row. */
  wide?: boolean;
  /** Id of a datalist of suggestions. */
  list?: string;
}) {
  return (
    <div className={clsx(wide && "sm:col-span-2 lg:col-span-3")}>
      <Input
        label={label}
        value={form[field] as string}
        onChange={(e) => set(field, e.target.value as never)}
        error={errors[field]}
        hint={hint}
        maxLength={maxLength}
        inputMode={inputMode}
        required={required}
        disabled={disabled}
        list={list}
        icon={prefix ? <span className="text-[14px] font-medium text-text-secondary">{prefix}</span> : undefined}
        autoComplete="off"
      />
    </div>
  );
}
