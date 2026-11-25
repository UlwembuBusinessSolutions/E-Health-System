import { Fragment, useId } from "react";
import clsx from "clsx";
import { AlertTriangle, Trash2 } from "lucide-react";
import { formatRands } from "./purchaseOrderLabels";
import { lineValue, packsOf, takesAboveMaximum, type FormLine } from "./purchaseOrderForm";

interface OrderLinesEditorProps {
  lines: FormLine[];
  problems: Record<string, string>;
  /** Functional, so fast typing in two lines never loses a keystroke. */
  onChange: (update: (lines: FormLine[]) => FormLine[]) => void;
}

/** The products on the order: packs to order against the clinic's stock levels, and a reason when going past the maximum. */
export function OrderLinesEditor({ lines, problems, onChange }: OrderLinesEditorProps) {
  const baseId = useId();
  const setLine = (productId: string, patch: Partial<FormLine>) =>
    onChange((current) => current.map((line) => (line.productId === productId ? { ...line, ...patch } : line)));
  const remove = (productId: string) => onChange((current) => current.filter((line) => line.productId !== productId));

  return (
    <div className="relative overflow-x-auto">
      <table className="w-full min-w-[64rem] text-[13.5px]" aria-label="Order lines">
        <thead>
          <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
            <th scope="col" className="py-2.5 pr-3">Product</th>
            <th scope="col" className="px-3 py-2.5 text-right">On hand</th>
            <th scope="col" className="px-3 py-2.5 text-right">On order</th>
            <th scope="col" className="px-3 py-2.5 text-right">Min / max</th>
            <th scope="col" className="px-3 py-2.5 text-right">Suggested</th>
            <th scope="col" className="px-3 py-2.5">Packs</th>
            <th scope="col" className="px-3 py-2.5 text-right">Units</th>
            <th scope="col" className="px-3 py-2.5 text-right">Pack cost</th>
            <th scope="col" className="px-3 py-2.5 text-right">Line total</th>
            <th scope="col" className="py-2.5 pl-3"><span className="sr-only">Remove</span></th>
          </tr>
        </thead>
        <tbody>
          {lines.map((line) => {
            const packs = packsOf(line);
            const aboveMax = takesAboveMaximum(line);
            const problem = problems[line.productId];
            const inputId = `${baseId}-${line.productId}`;
            return (
              <Fragment key={line.productId}>
                <tr className={clsx("border-t border-border-subtle", problem && "bg-critical-50/40")}>
                  <td className="py-2.5 pr-3 align-top">
                    <label htmlFor={inputId} className="font-medium text-text-primary">{line.name}</label>
                    <span className="block text-[12px] text-text-secondary">
                      <span className="font-mono">{line.code}</span> · {line.unitsPerPack > 1 ? `${line.unitsPerPack} per pack` : "sold singly"}
                    </span>
                  </td>
                  <td className="px-3 py-2.5 text-right align-top tabular-nums">{line.onHand.toLocaleString("en-US")}</td>
                  <td className="px-3 py-2.5 text-right align-top tabular-nums">{line.onOrder.toLocaleString("en-US")}</td>
                  <td className="px-3 py-2.5 text-right align-top tabular-nums">{line.minimum ?? "—"} / {line.maximum ?? "—"}</td>
                  <td className="px-3 py-2.5 text-right align-top">
                    {line.suggestedPacks === null ? (
                      <span className="text-text-secondary" title="No maximum is set for this clinic">—</span>
                    ) : (
                      <span className="inline-flex items-center gap-2">
                        <span className="tabular-nums">{line.suggestedPacks}</span>
                        {line.suggestedPacks > 0 && String(line.suggestedPacks) !== line.packs.trim() && (
                          <button
                            type="button"
                            onClick={() => setLine(line.productId, { packs: String(line.suggestedPacks) })}
                            className="rounded-md px-1.5 py-0.5 text-[12px] font-semibold text-text-accent hover:bg-surface-sunken focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
                          >
                            Use
                          </button>
                        )}
                      </span>
                    )}
                  </td>
                  <td className="px-3 py-2 align-top">
                    <input
                      id={inputId}
                      inputMode="numeric"
                      value={line.packs}
                      onChange={(e) => {
                        const packsTyped = e.target.value.replace(/[^\d]/g, "").slice(0, 5);
                        setLine(line.productId, { packs: packsTyped });
                      }}
                      aria-invalid={!!problem}
                      aria-describedby={problem ? `${inputId}-problem` : undefined}
                      className={clsx(
                        "h-10 w-24 rounded-lg border bg-surface-raised px-3 text-right text-[14px] tabular-nums text-text-primary",
                        "focus:outline-none focus:ring-2 focus:ring-brand-400/40",
                        problem ? "border-danger-500" : "border-border-strong focus:border-brand-500",
                      )}
                    />
                  </td>
                  <td className="px-3 py-2.5 text-right align-top tabular-nums">{packs === null ? "—" : (packs * line.unitsPerPack).toLocaleString("en-US")}</td>
                  <td className="px-3 py-2.5 text-right align-top tabular-nums">{formatRands(line.packCost)}</td>
                  <td className="px-3 py-2.5 text-right align-top font-medium tabular-nums">{formatRands(lineValue(line))}</td>
                  <td className="py-2 pl-3 align-top">
                    <button
                      type="button"
                      onClick={() => remove(line.productId)}
                      aria-label={`Remove ${line.name}`}
                      className="inline-flex size-10 items-center justify-center rounded-lg text-text-secondary hover:bg-surface-sunken hover:text-critical-600 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
                    >
                      <Trash2 className="size-4" aria-hidden />
                    </button>
                  </td>
                </tr>
                {(aboveMax || problem) && (
                  <tr className={clsx(problem && "bg-critical-50/40")}>
                    <td colSpan={10} className="pb-3 pr-3">
                      {aboveMax && (
                        <div className="flex flex-wrap items-center gap-3 rounded-lg bg-warning-50 px-3 py-2 text-[13px] text-warning-600">
                          <AlertTriangle className="size-4 shrink-0" aria-hidden />
                          <span>Takes the clinic above its maximum of {line.maximum} units.</span>
                          <input
                            value={line.aboveMaxReason}
                            maxLength={300}
                            onChange={(e) => setLine(line.productId, { aboveMaxReason: e.target.value })}
                            placeholder="Why order more? (required)"
                            aria-label={`Reason for ordering above the maximum: ${line.name}`}
                            className="h-9 min-w-[16rem] flex-1 rounded-lg border border-border-strong bg-surface-raised px-3 text-[13.5px] text-text-primary focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-400/40"
                          />
                        </div>
                      )}
                      {problem && <p id={`${inputId}-problem`} className="mt-1.5 text-[12.5px] font-medium text-critical-600">{problem}</p>}
                    </td>
                  </tr>
                )}
              </Fragment>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
