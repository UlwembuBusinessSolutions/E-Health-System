import { useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Calculator, Link2, Link2Off, PackageSearch, SlidersHorizontal } from "lucide-react";
import {
  changeAuthorisedItems,
  getLevelSuggestion,
  listAuthorisedItems,
  setItemLevels,
  type AuthorisedItem,
} from "@/shared/api/pharmacyDemanders";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import { Switch } from "@/shared/components/Switch";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ConfirmDialog } from "@/pharmacy/components/ConfirmDialog";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { Modal } from "@/pharmacy/components/Modal";
import { PaginationFooter } from "@/pharmacy/components/PaginationFooter";
import { SearchInput } from "@/pharmacy/components/SearchInput";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";

const PAGE_SIZE = 10;
type Show = "all" | "linked" | "unlinked";

// Tshwane's Authorised Items: the products this demander may requisition,
// each with the demander's own min and max. A switch saves at once; "Link /
// Unlink all visible" act on every product the search and filter show.
export function AuthorisedItems({ demanderId, canEdit }: { demanderId: string; canEdit: boolean }) {
  const { showToast } = useToast();
  const queryClient = useQueryClient();
  const items = useQuery({ queryKey: pharmacyKeys.demanders.items(demanderId), queryFn: () => listAuthorisedItems(demanderId) });
  const [query, setQuery] = useState("");
  const [show, setShow] = useState<Show>("all");
  const [page, setPage] = useState(0);
  const [bulk, setBulk] = useState<"link" | "unlink" | null>(null);
  const [levels, setLevels] = useState<AuthorisedItem | null>(null);

  const all = items.data ?? [];
  const visible = useMemo(() => {
    const needle = query.trim().toLowerCase();
    return all.filter((p) => {
      const matches = !needle || [p.description, p.icn, p.ecn].some((v) => v?.toLowerCase().includes(needle));
      return matches && (show === "all" || (show === "linked") === p.linked);
    });
  }, [all, query, show]);
  const linkedCount = all.filter((p) => p.linked).length;
  const refresh = () => void queryClient.invalidateQueries({ queryKey: pharmacyKeys.demanders.all });

  const change = useMutation({
    mutationFn: ({ link, unlink }: { link: string[]; unlink: string[] }) => changeAuthorisedItems(demanderId, link, unlink),
    onSuccess: (result) => {
      refresh();
      if (result.linked + result.unlinked > 1) showToast(result.linked ? `${result.linked} products authorised.` : `${result.unlinked} products withdrawn.`, "success");
      setBulk(null);
    },
    onError: (error) => {
      showToast(describeError(error, "The change couldn't be saved."), "error");
      setBulk(null);
    },
  });

  if (items.isError) return <ErrorState message={describeError(items.error)} onRetry={() => void items.refetch()} />;
  if (items.isLoading) return <SkeletonRows rows={6} />;
  const pageRows = visible.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE);
  const toChange = bulk === "link" ? visible.filter((p) => !p.linked) : visible.filter((p) => p.linked);

  return (
    <div className="space-y-4">
      <p className="text-[13px] text-text-secondary">
        Products authorised here appear in this demander's requisitions. Use the switch to authorise or withdraw a product, and set the demander's own min and max.
      </p>
      <dl className="grid grid-cols-3 gap-3">
        <Stat label="All products" value={all.length} />
        <Stat label="Authorised" value={linkedCount} />
        <Stat label="Not authorised" value={all.length - linkedCount} />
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
            options={[{ value: "all", label: "All products" }, { value: "linked", label: "Authorised only" }, { value: "unlinked", label: "Not authorised" }]}
          />
        </div>
        {canEdit && (
          <div className="flex gap-2">
            <Button variant="secondary" icon={<Link2 className="size-4" aria-hidden />} disabled={!visible.some((p) => !p.linked)} onClick={() => setBulk("link")}>Link all visible</Button>
            <Button variant="secondary" icon={<Link2Off className="size-4" aria-hidden />} disabled={!visible.some((p) => p.linked)} onClick={() => setBulk("unlink")}>Unlink all visible</Button>
          </div>
        )}
      </div>

      {visible.length === 0 ? (
        <EmptyState icon={PackageSearch} title="No products match" description="Try another search or show all products." />
      ) : (
        <div className="overflow-x-auto rounded-lg border border-border-subtle">
          <table className="w-full min-w-[48rem] text-[13.5px]" aria-label="Authorised items">
            <thead>
              <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                <th scope="col" className="px-4 py-2.5">Product</th>
                <th scope="col" className="px-3 py-2.5">ICN</th>
                <th scope="col" className="px-3 py-2.5">ECN</th>
                <th scope="col" className="px-3 py-2.5 text-right">Min</th>
                <th scope="col" className="px-3 py-2.5 text-right">Max</th>
                <th scope="col" className="px-3 py-2.5 text-right">Authorised</th>
                <th scope="col" className="px-4 py-2.5 text-right">Levels</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border-subtle">
              {pageRows.map((p) => (
                <tr key={p.id} className={p.linked ? "bg-success-50/60" : undefined}>
                  <td className="px-4 py-2.5">
                    <span className="font-medium text-text-primary">{p.description}</span>
                    {!p.active && <span className="ml-2 rounded-full bg-ink-100 px-2 py-0.5 text-[11.5px] font-semibold text-ink-600">Inactive</span>}
                  </td>
                  <td className="px-3 py-2.5 font-mono text-[12.5px]">{p.icn}</td>
                  <td className="px-3 py-2.5 font-mono text-[12.5px]">{p.ecn ?? "—"}</td>
                  <td className="px-3 py-2.5 text-right tabular-nums">{p.linked ? (p.min ?? "—") : "—"}</td>
                  <td className="px-3 py-2.5 text-right tabular-nums">{p.linked ? (p.max ?? "—") : "—"}</td>
                  <td className="px-3 py-2.5 text-right">
                    <Switch
                      checked={p.linked}
                      disabled={!canEdit || change.isPending}
                      onChange={(on) => change.mutate(on ? { link: [p.id], unlink: [] } : { link: [], unlink: [p.id] })}
                      label={`${p.linked ? "Withdraw" : "Authorise"} ${p.description}`}
                    />
                  </td>
                  <td className="px-4 py-2.5 text-right">
                    {p.linked && canEdit && (
                      <Button variant="ghost" icon={<SlidersHorizontal className="size-4" aria-hidden />} onClick={() => setLevels(p)} aria-label={`Set min and max for ${p.description}`}>
                        Min / max
                      </Button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <PaginationFooter page={page} size={PAGE_SIZE} totalItems={visible.length} hasMore={(page + 1) * PAGE_SIZE < visible.length} onPageChange={setPage} />

      <ConfirmDialog
        open={bulk !== null}
        title={bulk === "link" ? "Authorise all visible products?" : "Withdraw all visible products?"}
        body={`${toChange.length} product${toChange.length === 1 ? "" : "s"} will be ${bulk === "link" ? "authorised for" : "withdrawn from"} this demander.`}
        confirmLabel={bulk === "link" ? "Authorise" : "Withdraw"}
        loading={change.isPending}
        onConfirm={() => change.mutate(bulk === "link" ? { link: toChange.map((p) => p.id), unlink: [] } : { link: [], unlink: toChange.map((p) => p.id) })}
        onCancel={() => setBulk(null)}
      />
      {levels && <LevelsDialog demanderId={demanderId} item={levels} onClose={() => setLevels(null)} onSaved={refresh} />}
    </div>
  );
}

// Tshwane's "Demander MIN/MAX": current values, and suggested ones from
// average daily consumption x lead time / x review period.
function LevelsDialog({ demanderId, item, onClose, onSaved }: { demanderId: string; item: AuthorisedItem; onClose: () => void; onSaved: () => void }) {
  const { showToast } = useToast();
  const [min, setMin] = useState(item.min === null ? "" : String(item.min));
  const [max, setMax] = useState(item.max === null ? "" : String(item.max));
  const [error, setError] = useState<string | null>(null);
  const suggestion = useQuery({ queryKey: ["pharmacy", "demanders", "suggestion", demanderId, item.id], queryFn: () => getLevelSuggestion(demanderId, item.id) });
  const s = suggestion.data;

  const save = useMutation({
    mutationFn: () => setItemLevels(demanderId, item.id, min === "" ? null : Number(min), max === "" ? null : Number(max)),
    onSuccess: () => {
      showToast(`Min and max saved for ${item.description}.`, "success");
      onSaved();
      onClose();
    },
    onError: (e) => setError(describeError(e, "The levels couldn't be saved.")),
  });

  function submit() {
    if (min !== "" && max !== "" && Number(min) > Number(max)) return setError("The min can't be more than the max.");
    setError(null);
    save.mutate();
  }

  return (
    <Modal
      open
      title="Demander min / max"
      description={item.description}
      onClose={onClose}
      dismissible={!save.isPending}
      footer={
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={save.isPending}>Close</Button>
          <Button onClick={submit} loading={save.isPending}>Save changes</Button>
        </div>
      }
    >
      <div className="space-y-5">
        <div className="grid grid-cols-2 gap-4">
          <Input label="Min" value={min} onChange={(e) => setMin(e.target.value.replace(/[^0-9]/g, ""))} inputMode="numeric" maxLength={8} autoComplete="off" />
          <Input label="Max" value={max} onChange={(e) => setMax(e.target.value.replace(/[^0-9]/g, ""))} inputMode="numeric" maxLength={8} autoComplete="off" />
        </div>
        <section className="rounded-lg border border-border-subtle p-4">
          <h4 className="text-[13.5px] font-semibold text-text-primary">Suggested</h4>
          <p className="mt-1 text-[12.5px] text-text-secondary">
            Average daily use = what the clinic dispensed in the last 30 days ÷ 30. Min = that × the lead time; max = that × the review period.
          </p>
          {suggestion.isLoading ? (
            <SkeletonRows rows={1} />
          ) : s ? (
            <>
              <dl className="mt-3 grid grid-cols-2 gap-3 text-[13.5px] sm:grid-cols-4">
                <Fact label="Avg daily use" value={String(s.avgDailyConsumption)} />
                <Fact label="Lead time" value={s.leadTimeDays === null ? "Not set" : `${s.leadTimeDays} days`} />
                <Fact label="Review period" value={s.reviewPeriodDays === null ? "Not set" : `${s.reviewPeriodDays} days`} />
                <Fact label="Suggested" value={`${s.suggestedMin ?? "—"} / ${s.suggestedMax ?? "—"}`} />
              </dl>
              {(s.leadTimeDays === null || s.reviewPeriodDays === null) && (
                <p className="mt-2 text-[12.5px] text-text-secondary">Set the lead time and review period on the product's Status & Stock tab for this clinic to get both numbers.</p>
              )}
              <Button
                variant="secondary"
                className="mt-3"
                icon={<Calculator className="size-4" aria-hidden />}
                disabled={s.suggestedMin === null && s.suggestedMax === null}
                onClick={() => {
                  if (s.suggestedMin !== null) setMin(String(s.suggestedMin));
                  if (s.suggestedMax !== null) setMax(String(s.suggestedMax));
                }}
              >
                Use suggested levels
              </Button>
            </>
          ) : (
            <p className="mt-2 text-[13px] text-text-secondary">No suggestion available.</p>
          )}
        </section>
        {error && <p role="alert" className="text-[13px] text-danger-500">{error}</p>}
      </div>
    </Modal>
  );
}

function Fact({ label, value }: { label: string; value: string }) {
  return (
    <div>
      <dt className="text-[12px] text-text-secondary">{label}</dt>
      <dd className="mt-0.5 font-medium tabular-nums text-text-primary">{value}</dd>
    </div>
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
