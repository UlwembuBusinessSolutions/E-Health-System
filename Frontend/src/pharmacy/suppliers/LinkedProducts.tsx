import { useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link2, Link2Off, PackageSearch } from "lucide-react";
import { changeSupplierProducts, listSupplierProducts, type LinkableProduct } from "@/shared/api/pharmacySuppliers";
import { Button } from "@/shared/components/Button";
import { Select } from "@/shared/components/Select";
import { Switch } from "@/shared/components/Switch";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ConfirmDialog } from "@/pharmacy/components/ConfirmDialog";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { PaginationFooter } from "@/pharmacy/components/PaginationFooter";
import { SearchInput } from "@/pharmacy/components/SearchInput";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";

const PAGE_SIZE = 10;
type Show = "all" | "linked" | "unlinked";

// Tshwane's Linked Products tab: the products this supplier supplies.
// Linked products are what the reorder screen lists for the supplier.
// Each switch saves at once; "Link / Unlink all visible" act on every
// product the search and filter leave showing.
export function LinkedProducts({ supplierId, canLink }: { supplierId: string; canLink: boolean }) {
  const { showToast } = useToast();
  const queryClient = useQueryClient();
  const products = useQuery({ queryKey: pharmacyKeys.suppliers.products(supplierId), queryFn: () => listSupplierProducts(supplierId) });
  const [query, setQuery] = useState("");
  const [show, setShow] = useState<Show>("all");
  const [page, setPage] = useState(0);
  const [bulk, setBulk] = useState<"link" | "unlink" | null>(null);

  const all = products.data ?? [];
  const visible = useMemo(() => {
    const needle = query.trim().toLowerCase();
    return all.filter((p) => {
      const matches = !needle || [p.description, p.icn, p.ecn].some((v) => v?.toLowerCase().includes(needle));
      return matches && (show === "all" || (show === "linked") === p.linked);
    });
  }, [all, query, show]);
  const linkedCount = all.filter((p) => p.linked).length;

  const change = useMutation({
    mutationFn: ({ link, unlink }: { link: string[]; unlink: string[] }) => changeSupplierProducts(supplierId, link, unlink),
    onSuccess: (result) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.suppliers.all });
      if (result.linked + result.unlinked > 1) {
        showToast(result.linked ? `${result.linked} products linked.` : `${result.unlinked} products unlinked.`, "success");
      }
      setBulk(null);
    },
    onError: (error) => {
      showToast(describeError(error, "The change couldn't be saved."), "error");
      setBulk(null);
    },
  });

  if (products.isError) return <ErrorState message={describeError(products.error)} onRetry={() => void products.refetch()} />;
  if (products.isLoading) return <SkeletonRows rows={6} />;

  const pageRows = visible.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE);
  const toChange = bulk === "link" ? visible.filter((p) => !p.linked) : visible.filter((p) => p.linked);

  return (
    <div className="space-y-4">
      <p className="text-[13px] text-text-secondary">
        Products linked here are listed for this supplier when you reorder. Use the switch next to each product to link or unlink it.
      </p>
      <dl className="grid grid-cols-3 gap-3">
        <Stat label="All products" value={all.length} />
        <Stat label="Linked" value={linkedCount} />
        <Stat label="Unlinked" value={all.length - linkedCount} />
      </dl>
      <div className="flex flex-col gap-3 lg:flex-row lg:items-end">
        <div className="flex-1">
          <SearchInput label="Search by name or code" onSearch={(q) => { setQuery(q); setPage(0); }} />
        </div>
        <div className="w-full lg:w-48">
          <Select
            label="Show"
            value={show}
            onChange={(e) => { setShow(e.target.value as Show); setPage(0); }}
            options={[{ value: "all", label: "All products" }, { value: "linked", label: "Linked only" }, { value: "unlinked", label: "Unlinked only" }]}
          />
        </div>
        {canLink && (
          <div className="flex gap-2">
            <Button variant="secondary" icon={<Link2 className="size-4" aria-hidden />} disabled={!visible.some((p) => !p.linked)} onClick={() => setBulk("link")}>
              Link all visible
            </Button>
            <Button variant="secondary" icon={<Link2Off className="size-4" aria-hidden />} disabled={!visible.some((p) => p.linked)} onClick={() => setBulk("unlink")}>
              Unlink all visible
            </Button>
          </div>
        )}
      </div>

      {visible.length === 0 ? (
        <EmptyState icon={PackageSearch} title="No products match" description="Try another search or show all products." />
      ) : (
        <div className="overflow-x-auto rounded-lg border border-border-subtle">
          <table className="w-full min-w-[40rem] text-[13.5px]" aria-label="Linked products">
            <thead>
              <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                <th scope="col" className="px-4 py-2.5">Product</th>
                <th scope="col" className="px-3 py-2.5">ICN</th>
                <th scope="col" className="px-3 py-2.5">ECN</th>
                <th scope="col" className="px-3 py-2.5">Category</th>
                <th scope="col" className="px-4 py-2.5 text-right">Linked</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border-subtle">
              {pageRows.map((product) => (
                <ProductRow
                  key={product.id}
                  product={product}
                  disabled={!canLink || change.isPending}
                  onToggle={(on) => change.mutate(on ? { link: [product.id], unlink: [] } : { link: [], unlink: [product.id] })}
                />
              ))}
            </tbody>
          </table>
        </div>
      )}
      <PaginationFooter page={page} size={PAGE_SIZE} totalItems={visible.length} hasMore={(page + 1) * PAGE_SIZE < visible.length} onPageChange={setPage} />

      <ConfirmDialog
        open={bulk !== null}
        title={bulk === "link" ? "Link all visible products?" : "Unlink all visible products?"}
        body={`${toChange.length} product${toChange.length === 1 ? "" : "s"} will be ${bulk === "link" ? "linked to" : "unlinked from"} this supplier.`}
        confirmLabel={bulk === "link" ? "Link products" : "Unlink products"}
        loading={change.isPending}
        onConfirm={() => change.mutate(bulk === "link" ? { link: toChange.map((p) => p.id), unlink: [] } : { link: [], unlink: toChange.map((p) => p.id) })}
        onCancel={() => setBulk(null)}
      />
    </div>
  );
}

function ProductRow({ product, disabled, onToggle }: { product: LinkableProduct; disabled: boolean; onToggle: (on: boolean) => void }) {
  return (
    <tr className={product.linked ? "bg-success-50/60" : undefined}>
      <td className="px-4 py-2.5">
        <span className="font-medium text-text-primary">{product.description}</span>
        {!product.active && <span className="ml-2 rounded-full bg-ink-100 px-2 py-0.5 text-[11.5px] font-semibold text-ink-600">Inactive</span>}
      </td>
      <td className="px-3 py-2.5 font-mono text-[12.5px]">{product.icn}</td>
      <td className="px-3 py-2.5 font-mono text-[12.5px]">{product.ecn ?? "—"}</td>
      <td className="px-3 py-2.5 text-text-secondary">{product.category ?? "—"}</td>
      <td className="px-4 py-2.5 text-right">
        <Switch checked={product.linked} disabled={disabled} onChange={onToggle} label={`${product.linked ? "Unlink" : "Link"} ${product.description}`} />
      </td>
    </tr>
  );
}

function Stat({ label, value }: { label: string; value: number }) {
  return (
    <div className="rounded-lg border border-border-subtle px-4 py-3">
      <dt className="text-[12px] text-text-secondary">{label}</dt>
      <dd className="mt-0.5 text-[20px] font-semibold tabular-nums text-text-primary">{value.toLocaleString()}</dd>
    </div>
  );
}
