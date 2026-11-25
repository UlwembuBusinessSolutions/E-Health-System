import { useId } from "react";
import clsx from "clsx";

// A short question answered by picking one option ("Is the patient
// employed?" Yes / No). Behaves as a radio group.
export function ChoiceChips<T extends string>({
  label,
  options,
  value,
  onChange,
  required,
  hint,
  error,
  size = "md",
  hideLabel = false,
}: {
  label: string;
  options: Array<{ value: T; label: string }>;
  value: T | "" | null | undefined;
  onChange: (value: T) => void;
  required?: boolean;
  hint?: string;
  error?: string;
  size?: "md" | "sm";
  // The question is already asked by a heading above: keep it for screen readers only.
  hideLabel?: boolean;
}) {
  const labelId = useId();
  return (
    <div className="flex flex-col gap-1.5">
      <span id={labelId} className={hideLabel ? "sr-only" : "text-[13px] font-medium text-text-primary"}>
        {label}
        {required && <span className="ml-0.5 text-critical-600">*</span>}
      </span>
      <div role="radiogroup" aria-labelledby={labelId} className="flex flex-wrap gap-2">
        {options.map((option) => {
          const selected = option.value === value;
          return (
            <button
              key={option.value}
              type="button"
              role="radio"
              aria-checked={selected}
              onClick={() => onChange(option.value)}
              className={clsx(
                "rounded-lg border font-medium transition-colors duration-150",
                "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                size === "md" ? "h-10 min-w-[88px] px-4 text-[14px]" : "h-9 px-3.5 text-[13px]",
                selected
                  ? "border-brand-500 bg-brand-500/10 text-text-accent ring-1 ring-brand-500"
                  : "border-border-strong bg-surface-raised text-text-primary hover:bg-surface-sunken",
              )}
            >
              {option.label}
            </button>
          );
        })}
      </div>
      {error ? (
        <p role="alert" className="text-[12.5px] text-critical-600">
          {error}
        </p>
      ) : (
        hint && <p className="text-[12.5px] text-text-secondary">{hint}</p>
      )}
    </div>
  );
}
