import { useId, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import clsx from "clsx";
import { Search, X } from "lucide-react";
import { searchRequisitionProducts, type FormOptions, type FormProduct } from "@/shared/api/pharmacyRequisitions";
import { Button } from "@/shared/components/Button";
import { StatusPill } from "@/shared/components/StatusPill";
import { useDebouncedValue } from "@/pharmacy/lib/useDebouncedValue";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { unitLabel } from "@/pharmacy/lib/units";
import { formatRands } from "./requisitionLabels";
import { lineFromProduct, quantityOf, type FormLine } from "./requisitionForm";

interface RequisitionItemsProps {
  options: FormOptions;
  lines: FormLine[];
  /** Receives a function of the current lines, so quick successive edits never undo each other. */
  onChange: (update: (lines: FormLine[]) => FormLine[]) => void;
  lastRequisition?: { number: string; onCopy: () => void } | null;
}

/** The requested items: a search to add products, quick fills, and one editable row per product. */
export function RequisitionItems({ options, lines, onChange, lastRequisition }: RequisitionItemsProps) {
  const searchId = useId();
  const [text, setText] = useState("");
  const q = useDebouncedValue(text.trim(), 250);
  const demanderId = options.demander.id;
  const results = useQuery({
    queryKey: pharmacyKeys.requisitions.products(demanderId, q),
    queryFn: () => searchRequisitionProducts(demanderId, q),
    enabled: q.length >= 2,
  });
  const chosen = new Set(lines.map((line) => line.productId));
  const belowMinimum = options.authorisedItems.filter((item) => item.min !== null && item.wardHas < item.min
    && !chosen.has(item.productId));
  const withSuggestion = lines.filter((line) => line.suggested !== null && line.suggested > 0);

  const add = (products: FormProduct[]) => onChange((current) => {
    const have = new Set(current.map((line) => line.productId));
    return [...current, ...products.filter((p) => !have.has(p.productId)).map((p) => lineFromProduct(p))];
  });
  const update = (productId: string, patch: Partial<FormLine>) =>
    onChange((current) => current.map((line) => (line.productId === productId ? { ...line, ...patch } : line)));
  const remove = (productId: string) => onChange((current) => current.filter((line) => line.productId !== productId));
  const useAllSuggested = () => onChange((current) => current.map((line) =>
    (line.suggested !== null && line.suggested > 0 ? { ...line, quantity: String(line.suggested) } : line)));

  const found = (results.data ?? []).filter((product) => !chosen.has(product.productId));
  return (
    <div>
      <div className="mb-3 flex flex-wrap items-center gap-2">
        {belowMinimum.length > 0 && (
          <Button variant="secondary" onClick={() => add(belowMinimum)}>
            Add everything below minimum ({belowMinimum.length})
          </Button>
        )}
        {lastRequisition && (
          <Button variant="secondary" onClick={lastRequisition.onCopy}>
            Copy last requisition ({lastRequisition.number})
          </Button>
        )}
        {withSuggestion.length > 0 && (
          <Button variant="ghost" onClick={useAllSuggested}>Use all suggested</Button>
        )}
      </div>

      <label htmlFor={searchId} className="mb-1.5 block text-[13px] font-medium text-text-primary">
        {options.demander.restrictItems ? "Add one of the ward's authorised items" : "Add a product"}
      </label>
      <div className="relative mb-2">
        <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-text-secondary" aria-hidden />
        <input
          id={searchId}
          type="search"
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder="Type a name or code"
          className="h-11 w-full rounded-lg border border-border-strong bg-surface-raised pl-9 pr-3 text-[14px] text-text-primary focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-200"
        />
      </div>
      {q.length >= 2 && (
        <div className="mb-4 overflow-hidden rounded-lg border border-border-subtle" aria-live="polite">
          {results.isLoading ? (
            <p className="px-3 py-2.5 text-[13px] text-text-secondary">Searching…</p>
          ) : found.length === 0 ? (
            <p className="px-3 py-2.5 text-[13px] text-text-secondary">
              {options.demander.restrictItems
                ? `No authorised item matches. ${options.demander.name} can only ask for its authorised items; the pharmacy can add more.`
                : "No product matches."}
            </p>
          ) : (
            <ul className="max-h-64 divide-y divide-border-subtle overflow-y-auto">
              {found.map((product) => (
                <li key={product.productId}>
                  <button
                    type="button"
                    onClick={() => { add([product]); setText(""); }}
                    className="flex w-full items-center justify-between gap-3 px-3 py-2.5 text-left hover:bg-surface-sunken focus-visible:bg-surface-sunken focus-visible:outline-none"
                  >
                    <span>
                      <span className="block text-[13.5px] font-medium text-text-primary">{product.name}</span>
                      <span className="font-mono text-[12px] text-text-secondary">{product.code}</span>
                    </span>
                    <span className="text-[12.5px] text-text-secondary">Ward has {product.wardHas}{product.max !== null && ` · max ${product.max}`}</span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}

      {lines.length === 0 ? (
        <p className="rounded-lg border border-dashed border-border-strong px-4 py-6 text-center text-[13.5px] text-text-secondary">
          No items yet. Search above to add one.
        </p>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[56rem] text-[13.5px]" aria-label="Requested items">
            <thead>
              <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                <th scope="col" className="py-2.5 pr-3">Product</th>
                <th scope="col" className="px-3 py-2.5 text-right">Ward has</th>
                <th scope="col" className="px-3 py-2.5 text-right">Min / Max</th>
                <th scope="col" className="px-3 py-2.5 text-right">Suggested</th>
                <th scope="col" className="px-3 py-2.5 text-right">Request</th>
                <th scope="col" className="px-3 py-2.5 text-right">Value</th>
                <th scope="col" className="px-3 py-2.5">Reason (optional)</th>
                <th scope="col" className="py-2.5 pl-3"><span className="sr-only">Remove</span></th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border-subtle">
              {lines.map((line) => {
                const quantity = quantityOf(line);
                return (
                  <tr key={line.productId}>
                    <td className="py-2.5 pr-3">
                      <span className="block font-medium text-text-primary">{line.name}</span>
                      <span className="font-mono text-[12px] text-text-secondary">{line.code}</span>
                    </td>
                    <td className="px-3 py-2.5 text-right">
                      <StatusPill tone={line.wardHas === 0 ? "danger" : line.min !== null && line.wardHas < line.min ? "warning" : "neutral"}>
                        {line.wardHas === 0 ? "None" : String(line.wardHas)}
                      </StatusPill>
                    </td>
                    <td className="px-3 py-2.5 text-right tabular-nums">{line.min ?? "–"} / {line.max ?? "–"}</td>
                    <td className="px-3 py-2.5 text-right">
                      {line.suggested === null ? (
                        <span className="text-text-secondary">–</span>
                      ) : (
                        <button
                          type="button"
                          onClick={() => update(line.productId, { quantity: String(Math.max(1, line.suggested ?? 1)) })}
                          className="rounded-md px-1.5 py-0.5 font-semibold text-text-accent tabular-nums hover:bg-surface-sunken"
                          title="Max − what the ward has. Click to use it."
                          aria-label={`Use the suggested ${line.suggested} for ${line.name}`}
                        >
                          {line.suggested}
                        </button>
                      )}
                    </td>
                    <td className="px-3 py-2.5 text-right">
                      <input
                        inputMode="numeric"
                        value={line.quantity}
                        aria-label={`Quantity of ${line.name}`}
                        aria-invalid={quantity < 1}
                        onChange={(e) => update(line.productId, { quantity: e.target.value.replace(/\D/g, "") })}
                        className={clsx(
                          "h-10 w-20 rounded-lg border bg-surface-raised px-2.5 text-right tabular-nums text-text-primary focus:outline-none focus:ring-2 focus:ring-brand-200",
                          quantity < 1 ? "border-danger-500" : "border-border-strong focus:border-brand-500",
                        )}
                      />
                      <span className="mt-0.5 block text-[11.5px] text-text-secondary">{unitLabel(line.unit, quantity)}</span>
                    </td>
                    <td className="px-3 py-2.5 text-right font-semibold tabular-nums">{formatRands(quantity * line.unitCost)}</td>
                    <td className="px-3 py-2.5">
                      <input
                        value={line.reason}
                        maxLength={300}
                        aria-label={`Reason for ${line.name}`}
                        placeholder="Why this amount"
                        onChange={(e) => update(line.productId, { reason: e.target.value })}
                        className="h-10 w-full min-w-44 rounded-lg border border-border-strong bg-surface-raised px-2.5 text-text-primary focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-200"
                      />
                    </td>
                    <td className="py-2.5 pl-3">
                      <button
                        type="button"
                        onClick={() => remove(line.productId)}
                        aria-label={`Remove ${line.name}`}
                        className="grid size-9 place-items-center rounded-lg text-text-secondary hover:bg-surface-sunken hover:text-danger-600"
                      >
                        <X className="size-4" aria-hidden />
                      </button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
