import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Check, PackageSearch } from "lucide-react";
import {
  searchOrderProducts,
  type FormOptions,
  type OrderProduct,
  type OrderType,
  type ProductFilters,
} from "@/shared/api/pharmacyPurchaseOrders";
import { Button } from "@/shared/components/Button";
import { Select } from "@/shared/components/Select";
import { StatusPill } from "@/shared/components/StatusPill";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { CheckField } from "@/pharmacy/components/formFields";
import { Modal } from "@/pharmacy/components/Modal";
import { PaginationFooter } from "@/pharmacy/components/PaginationFooter";
import { SearchInput } from "@/pharmacy/components/SearchInput";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { ORDER_TYPE_LABEL, formatRands } from "./purchaseOrderLabels";

const PAGE_SIZE = 15;

interface ProductPickerDialogProps {
  open: boolean;
  facilityId: string;
  supplierId: string;
  supplierName: string;
  orderType: OrderType | "";
  lookups: Pick<FormOptions, "group1" | "group2" | "contracts">;
  /** Products already on the order: shown, but can't be added twice. */
  onOrder: Set<string>;
  onAdd: (products: OrderProduct[]) => void;
  onClose: () => void;
}

/**
 * Tshwane's Product Selector, without its trap: ticking here only chooses.
 * Nothing is added until "Add", and nothing is saved until the order is.
 */
export function ProductPickerDialog({ open, facilityId, supplierId, supplierName, orderType, lookups, onOrder, onAdd, onClose }: ProductPickerDialogProps) {
  const [q, setQ] = useState("");
  const [group1Id, setGroup1Id] = useState("");
  const [group2Id, setGroup2Id] = useState("");
  const [contractId, setContractId] = useState("");
  const [linkedOnly, setLinkedOnly] = useState(false);
  const [belowMinimumOnly, setBelowMinimumOnly] = useState(false);
  const [matchType, setMatchType] = useState(true);
  const [page, setPage] = useState(0);
  const [chosen, setChosen] = useState<Map<string, OrderProduct>>(new Map());

  const filters: ProductFilters = {
    facilityId,
    supplierId: supplierId || undefined,
    orderType: matchType && orderType ? orderType : undefined,
    q: q || undefined,
    group1Id: group1Id || undefined,
    group2Id: group2Id || undefined,
    contractId: contractId || undefined,
    linkedOnly: linkedOnly || undefined,
    belowMinimumOnly: belowMinimumOnly || undefined,
  };
  const products = useQuery({
    queryKey: pharmacyKeys.purchaseOrders.products({ ...filters, page }),
    queryFn: () => searchOrderProducts({ ...filters, page, size: PAGE_SIZE }),
    enabled: open && !!facilityId,
    placeholderData: keepPreviousData,
  });

  function refilter(apply: () => void) {
    apply();
    setPage(0);
  }

  function toggle(product: OrderProduct) {
    setChosen((current) => {
      const next = new Map(current);
      if (next.has(product.productId)) next.delete(product.productId);
      else next.set(product.productId, product);
      return next;
    });
  }

  function close() {
    setChosen(new Map());
    onClose();
  }

  function add() {
    onAdd([...chosen.values()]);
    setChosen(new Map());
  }

  const rows = products.data?.items ?? [];
  return (
    <Modal
      open={open}
      size="xl"
      title="Add products"
      description={`Stock figures are for this clinic. Suggested packs top it up to its maximum, counting what is already on order.`}
      onClose={close}
      footer={
        <div className="flex flex-wrap items-center justify-between gap-3">
          <p className="text-[13px] text-text-secondary" aria-live="polite">{chosen.size === 0 ? "Tick the products to add." : `${chosen.size} chosen`}</p>
          <div className="flex gap-3">
            <Button variant="secondary" onClick={close}>Cancel</Button>
            <Button disabled={chosen.size === 0} onClick={add}>{chosen.size > 1 ? `Add ${chosen.size} products` : "Add product"}</Button>
          </div>
        </div>
      }
    >
      <div className="flex flex-col gap-4">
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
          {/* Headed like the dropdowns beside it, so the box lines up with theirs instead of stretching to the row. */}
          <div className="flex flex-col gap-1.5">
            <span className="text-[13px] font-medium text-text-primary" aria-hidden>Search</span>
            <SearchInput label="Search" placeholder="Name, ICN, ECN or ATC" onSearch={(value) => refilter(() => setQ(value))} />
          </div>
          <Select label="Group 1" value={group1Id} onChange={(e) => refilter(() => setGroup1Id(e.target.value))}
            options={[{ value: "", label: "Any group" }, ...lookups.group1.map((o) => ({ value: o.id, label: o.label }))]} />
          <Select label="Group 2" value={group2Id} onChange={(e) => refilter(() => setGroup2Id(e.target.value))}
            options={[{ value: "", label: "Any group" }, ...lookups.group2.map((o) => ({ value: o.id, label: o.label }))]} />
          <Select label="Contract" value={contractId} onChange={(e) => refilter(() => setContractId(e.target.value))}
            options={[{ value: "", label: "Any contract" }, ...lookups.contracts.map((o) => ({ value: o.id, label: o.label }))]} />
        </div>
        <div className="grid grid-cols-1 gap-2 sm:grid-cols-3">
          <CheckField label={`Linked to ${supplierName || "the supplier"}`} checked={linkedOnly} onChange={(v) => refilter(() => setLinkedOnly(v))} />
          <CheckField label="Below the clinic's minimum" checked={belowMinimumOnly} onChange={(v) => refilter(() => setBelowMinimumOnly(v))} />
          <CheckField
            label={orderType ? `Bought as ${ORDER_TYPE_LABEL[orderType]}` : "Any order type"}
            hint={orderType ? undefined : "Choose the order type to narrow this"}
            checked={matchType && !!orderType}
            onChange={(v) => refilter(() => setMatchType(v))}
          />
        </div>

        {products.isError ? (
          <ErrorState message={describeError(products.error)} onRetry={() => void products.refetch()} />
        ) : products.isLoading ? (
          <SkeletonRows rows={5} />
        ) : rows.length === 0 ? (
          <EmptyState icon={PackageSearch} title="No products match" description="Clear a filter or search for something else." />
        ) : (
          <div className="relative overflow-x-auto rounded-xl border border-border-subtle">
            <table className="w-full min-w-[56rem] text-[13px]" aria-label="Products to add">
              <thead>
                <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                  <th scope="col" className="w-10 px-3 py-2.5"><span className="sr-only">Choose</span></th>
                  <th scope="col" className="px-3 py-2.5">Product</th>
                  <th scope="col" className="px-3 py-2.5">ATC · group</th>
                  <th scope="col" className="px-3 py-2.5 text-right">On hand</th>
                  <th scope="col" className="px-3 py-2.5 text-right">On order</th>
                  <th scope="col" className="px-3 py-2.5 text-right">Min / max</th>
                  <th scope="col" className="px-3 py-2.5 text-right">Suggested</th>
                  <th scope="col" className="px-3 py-2.5 text-right">Pack cost</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border-subtle">
                {rows.map((product) => {
                  const already = onOrder.has(product.productId);
                  const checked = chosen.has(product.productId);
                  return (
                    <tr key={product.productId} className={already ? "opacity-60" : "hover:bg-surface-sunken"}>
                      <td className="px-3 py-2">
                        {already ? (
                          <Check className="size-4 text-success-600" aria-label="Already on the order" />
                        ) : (
                          <input
                            type="checkbox"
                            className="size-4 accent-brand-500"
                            checked={checked}
                            onChange={() => toggle(product)}
                            aria-label={`Choose ${product.name}`}
                          />
                        )}
                      </td>
                      <td className="px-3 py-2">
                        <span className="font-medium text-text-primary">{product.name}</span>
                        <span className="mt-0.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-[12px] text-text-secondary">
                          <span className="font-mono">{product.code}</span>
                          <span>{product.unitsPerPack > 1 ? `${product.unitsPerPack} per pack` : "Sold singly"}</span>
                          {product.linked && <StatusPill tone="success">Linked</StatusPill>}
                          {product.belowMinimum && <StatusPill tone="warning">Below minimum</StatusPill>}
                          {already && <span>Already on the order</span>}
                        </span>
                      </td>
                      <td className="px-3 py-2 text-[12.5px]">{product.atc ?? "—"}<span className="block text-text-secondary">{product.group1 ?? ""}</span></td>
                      <td className="px-3 py-2 text-right tabular-nums">{product.onHand.toLocaleString("en-US")}</td>
                      <td className="px-3 py-2 text-right tabular-nums">{product.onOrder.toLocaleString("en-US")}</td>
                      <td className="px-3 py-2 text-right tabular-nums">{product.minimum ?? "—"} / {product.maximum ?? "—"}</td>
                      <td className="px-3 py-2 text-right tabular-nums">{product.suggestedPacks === null ? "—" : `${product.suggestedPacks} packs`}</td>
                      <td className="px-3 py-2 text-right tabular-nums">{formatRands(product.packCost)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
            <PaginationFooter page={page} size={PAGE_SIZE} totalItems={products.data?.total ?? 0} hasMore={products.data?.hasMore ?? false} onPageChange={setPage} />
          </div>
        )}
      </div>
    </Modal>
  );
}
