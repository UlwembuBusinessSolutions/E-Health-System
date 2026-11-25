import { useMemo, useState, type ReactNode } from "react";
import { Link } from "react-router-dom";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { AlertTriangle, Banknote, Boxes, CalendarClock, Columns3, Download, FileUp, ListTree, PackageCheck, Pencil, Plus, SearchX, TrendingDown } from "lucide-react";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { Switch } from "@/shared/components/Switch";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { PageToolbar } from "@/pharmacy/components/PageToolbar";
import { PaginationFooter } from "@/pharmacy/components/PaginationFooter";
import { SearchInput } from "@/pharmacy/components/SearchInput";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { LinkButton } from "@/pharmacy/stock/LinkButton";
import { downloadTextFile, formatCsv } from "@/pharmacy/lib/csv";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { useFacilitySelection } from "@/pharmacy/lib/useFacilitySelection";
import {
  getCatalogueProducts,
  setProductStocked,
  type CatalogueFilters,
  type CatalogueListCode,
  type CatalogueRow,
  type StockingDetails,
  type StockLevelFilter,
} from "@/shared/api/pharmacyCatalogue";
import { ORDER_TYPES, VEN_CLASSES, formatRand, orderTypeLabel } from "./catalogueRules";
import { ImportMasterListDialog } from "./ImportMasterListDialog";
import { StockingDialog } from "./StockingDialog";
import { useCatalogueLookups } from "./useCatalogueLookups";

const ICON = "size-4";
const PAGE_SIZES = [10, 20, 50, 100, 200];
// v2: every Tshwane column is shown until the user hides it.
const COLUMNS_KEY = "pharmacy.catalogue.columns.v2";

interface Column {
  key: string;
  header: string;
  cell: (row: CatalogueRow) => ReactNode;
  /** The plain value for the export. */
  text: (row: CatalogueRow) => string | number | null;
  align?: "right";
}

const dash = (value: ReactNode) => (value === null || value === undefined || value === "" ? <span className="text-text-secondary">—</span> : value);
const mono = (value: string | number | null) => dash(value === null ? null : <span className="font-mono text-[12.5px]">{value}</span>);

/** Tshwane's stock colours: ShortStock = Min > On hand, Overstock = Max < On hand. */
function stockLevel(row: CatalogueRow): "short" | "over" | null {
  if (row.minimum !== null && row.onHand < row.minimum) return "short";
  if (row.maximum !== null && row.onHand > row.maximum) return "over";
  return null;
}

// Tshwane's columns, in Tshwane's order, plus what is on hand. Description
// and the per-clinic switch are always shown; the rest can be hidden.
const COLUMNS: Column[] = [
  { key: "atc", header: "ATC", cell: (r) => mono(r.atcCode), text: (r) => r.atcCode },
  { key: "nsn", header: "NSN", cell: (r) => mono(r.nsn), text: (r) => r.nsn },
  { key: "ecn", header: "ECN", cell: (r) => mono(r.ecn), text: (r) => r.ecn },
  { key: "icn", header: "ICN", cell: (r) => mono(r.icn), text: (r) => r.icn },
  { key: "orderType", header: "Order type", cell: (r) => dash(orderTypeLabel(r.orderType)), text: (r) => orderTypeLabel(r.orderType) },
  { key: "ven", header: "VEN", cell: (r) => dash(r.ven), text: (r) => r.ven },
  { key: "category", header: "Category", cell: (r) => dash(r.category), text: (r) => r.category },
  { key: "group1", header: "Group 1", cell: (r) => dash(r.group1), text: (r) => r.group1 },
  { key: "group2", header: "Group 2", cell: (r) => dash(r.group2), text: (r) => r.group2 },
  { key: "contract", header: "Contract", cell: (r) => dash(r.contract), text: (r) => r.contract },
  { key: "safety", header: "Safety stock", cell: (r) => dash(r.safetyStock), text: (r) => r.safetyStock, align: "right" },
  { key: "moq", header: "MOQ", cell: (r) => dash(r.moq), text: (r) => r.moq, align: "right" },
  { key: "bin", header: "Default bin", cell: (r) => dash(r.binLocation), text: (r) => r.binLocation },
  { key: "min", header: "Min", cell: (r) => dash(r.minimum), text: (r) => r.minimum, align: "right" },
  { key: "max", header: "Max", cell: (r) => dash(r.maximum), text: (r) => r.maximum, align: "right" },
  {
    key: "onHand",
    header: "On hand",
    align: "right",
    text: (r) => r.onHand,
    cell: (r) => {
      const level = stockLevel(r);
      return (
        <span
          title={level === "short" ? "Short stock: below the minimum" : level === "over" ? "Overstock: above the maximum" : undefined}
          className={clsx("rounded px-1.5 py-0.5 font-medium", level === "short" && "bg-amber-50 text-amber-600", level === "over" && "bg-ink-100 text-ink-600")}
        >
          {r.onHand}
        </span>
      );
    },
  },
  { key: "cost", header: "Cost price", cell: (r) => dash(r.packCost === null ? null : formatRand(r.packCost)), text: (r) => r.packCost, align: "right" },
];

function useColumnChoice() {
  const [shown, setShown] = useState<Set<string>>(() => {
    try {
      const saved = JSON.parse(localStorage.getItem(COLUMNS_KEY) ?? "null");
      if (Array.isArray(saved)) return new Set(saved.filter((k): k is string => typeof k === "string"));
    } catch {
      // A damaged setting falls back to the defaults.
    }
    return new Set(COLUMNS.map((c) => c.key));
  });
  const toggle = (key: string) =>
    setShown((current) => {
      const next = new Set(current);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      localStorage.setItem(COLUMNS_KEY, JSON.stringify([...next]));
      return next;
    });
  return { shown, toggle };
}

type YesNo = "" | "yes" | "no";
const yesNo = (value: YesNo) => (value === "" ? undefined : value === "yes");

interface FilterState {
  q: string;
  status: YesNo;
  stocked: YesNo;
  ready: YesNo;
  stock: StockLevelFilter | "";
  categoryId: string;
  group1Id: string;
  group2Id: string;
  contractId: string;
  binLocationId: string;
  orderType: string;
  ven: string;
}
const NO_FILTERS: FilterState = { q: "", status: "yes", stocked: "", ready: "", stock: "", categoryId: "", group1Id: "", group2Id: "", contractId: "", binLocationId: "", orderType: "", ven: "" };

const STOCK_FILTERS: Array<{ value: StockLevelFilter; label: string }> = [
  { value: "BELOW_MIN", label: "Short stock (below min)" },
  { value: "ABOVE_MAX", label: "Overstock (above max)" },
  { value: "IN_STOCK", label: "In stock" },
  { value: "OUT_OF_STOCK", label: "Out of stock" },
  { value: "EXPIRING", label: "Expiring within 30 days" },
];

function toApiFilters(f: FilterState): CatalogueFilters {
  return {
    q: f.q || undefined,
    active: yesNo(f.status),
    stocked: yesNo(f.stocked),
    dispensingReady: yesNo(f.ready),
    stock: f.stock || undefined,
    categoryId: f.categoryId || undefined,
    group1Id: f.group1Id || undefined,
    group2Id: f.group2Id || undefined,
    contractId: f.contractId || undefined,
    binLocationId: f.binLocationId || undefined,
    orderType: (f.orderType || undefined) as CatalogueFilters["orderType"],
    ven: (f.ven || undefined) as CatalogueFilters["ven"],
  };
}

// Pharmacy -> Product Catalogue: every product the organisation keeps, as the
// chosen clinic sees it (its bin, its levels, what it has on hand and whether
// it stocks the item).
export function CatalogueListPage() {
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const { facilities, facilityId, selectFacility, isLoading: facilitiesLoading } = useFacilitySelection();
  const lookups = useCatalogueLookups();
  const columns = useColumnChoice();
  const [filters, setFilters] = useState<FilterState>(NO_FILTERS);
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);
  const [searchKey, setSearchKey] = useState(0);
  const [showColumns, setShowColumns] = useState(false);
  const [importing, setImporting] = useState(false);
  const [stockingRow, setStockingRow] = useState<CatalogueRow | null>(null);
  const [exporting, setExporting] = useState(false);

  const apiFilters = useMemo(() => toApiFilters(filters), [filters]);
  const list = useQuery({
    queryKey: [...pharmacyKeys.catalogue.list(facilityId, apiFilters), { page, size }],
    queryFn: () => getCatalogueProducts(facilityId, apiFilters, page, size),
    enabled: !!facilityId,
    placeholderData: keepPreviousData,
  });

  const facilityName = facilities.find((f) => f.id === facilityId)?.name ?? "this clinic";

  const stocking = useMutation({
    mutationFn: ({ row, stocked, details }: { row: CatalogueRow; stocked: boolean; details?: StockingDetails }) =>
      setProductStocked(row.id, facilityId, stocked, details),
    onSuccess: (saved, { row, stocked }) => {
      setStockingRow(null);
      showToast(stocked ? `${row.description} is now stocked here.` : `${row.description} was removed from this clinic.`, "success");
      // Tshwane: "Enabled for this clinic, but not yet dispensable".
      if (stocked && !saved.dispensingReady) {
        showToast(`Stocked here, but not ready to dispense yet. Still needed: ${saved.dispensingMissing.join(", ")}.`, "info");
      }
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.catalogue.all });
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.stock.all });
    },
    onError: (error) => showToast(describeError(error), "error"),
  });

  // Switching on needs the minimum, maximum, bin and Group 1 (Tshwane's
  // rule); a row without them opens a small form first.
  function toggleStocked(row: CatalogueRow, stocked: boolean) {
    if (stocked && (row.minimum === null || row.maximum === null || !row.binLocation || !row.group1)) {
      setStockingRow(row);
      return;
    }
    stocking.mutate({ row, stocked });
  }

  // Any change to what is listed starts again at the first page, and a reset
  // also empties the search box.
  const changeFilters = (next: FilterState) => {
    setFilters(next);
    setPage(0);
  };
  const resetTo = (next: FilterState) => {
    changeFilters(next);
    setSearchKey((k) => k + 1);
  };
  const set = <K extends keyof FilterState>(key: K, value: FilterState[K]) => changeFilters({ ...filters, [key]: value });
  const isFiltered = JSON.stringify(filters) !== JSON.stringify(NO_FILTERS);

  const visible = COLUMNS.filter((c) => columns.shown.has(c.key));
  const summary = list.data?.summary;
  const facilityQuery = `?facilityId=${facilityId}`;
  const listOptions = (code: CatalogueListCode) => lookups.items(code).map((i) => ({ value: i.id, label: i.active ? i.label : `${i.label} (off)` }));

  // Tshwane's Excel button: the whole filtered list, every column shown.
  async function exportList() {
    setExporting(true);
    try {
      const rows: CatalogueRow[] = [];
      for (let p = 0; ; p++) {
        const result = await getCatalogueProducts(facilityId, apiFilters, p, 200);
        rows.push(...result.items);
        if (!result.hasMore) break;
      }
      const header = ["Description", ...visible.map((c) => c.header), "Stocked here", "Dispensing ready", "Active"];
      const body = rows.map((r) => [r.description, ...visible.map((c) => String(c.text(r) ?? "")), r.stocked ? "Yes" : "No", r.dispensingReady ? "Yes" : "No", r.active ? "Yes" : "No"]);
      downloadTextFile(`product-catalogue-${facilityName.replace(/\W+/g, "-").toLowerCase()}.csv`, formatCsv([header, ...body]));
      showToast(`${rows.length} products exported.`, "success");
    } catch (error) {
      showToast(describeError(error, "The list couldn't be exported."), "error");
    } finally {
      setExporting(false);
    }
  }

  return (
    <div>
      <PageHeader title="Product Catalogue" description="Every product the pharmacy keeps: its codes, pack, pricing, classification and how each clinic stocks it." />

      <PageToolbar
        actions={
          <>
            <LinkButton to={`/app/pharmacy/catalogue/lists${facilityQuery}`} icon={<ListTree className={ICON} aria-hidden />}>
              Sub-lists
            </LinkButton>
            <Button variant="secondary" icon={<Download className={ICON} aria-hidden />} loading={exporting} disabled={!facilityId} onClick={() => void exportList()}>
              Export
            </Button>
            <Button variant="secondary" icon={<FileUp className={ICON} aria-hidden />} disabled={!facilityId} onClick={() => setImporting(true)}>
              Import master list
            </Button>
            <LinkButton variant="primary" to={`/app/pharmacy/catalogue/new${facilityQuery}`} icon={<Plus className={ICON} aria-hidden />}>
              Add product
            </LinkButton>
          </>
        }
      >
        <Select
          label="Clinic"
          options={facilities.map((facility) => ({ value: facility.id, label: facility.name }))}
          value={facilityId}
          onChange={(event) => {
            selectFacility(event.target.value);
            setPage(0);
          }}
          className="sm:w-64"
        />
      </PageToolbar>

      <div className="mb-5 grid grid-cols-2 gap-3 md:grid-cols-3 xl:grid-cols-6">
        <SummaryTile icon={Boxes} label="Total products" value={summary?.active} hint={summary ? `${summary.stockedHere} stocked here` : undefined} onClick={() => resetTo(NO_FILTERS)} />
        <SummaryTile icon={TrendingDown} label="Below minimum" value={summary?.belowMinimum} tone={summary && summary.belowMinimum > 0 ? "warning" : undefined} onClick={() => resetTo({ ...NO_FILTERS, stock: "BELOW_MIN" })} />
        <SummaryTile icon={PackageCheck} label="In stock" value={summary?.inStock} onClick={() => resetTo({ ...NO_FILTERS, stock: "IN_STOCK" })} />
        <SummaryTile icon={CalendarClock} label="Expiring" hint="within 30 days" value={summary?.expiringSoon} tone={summary && summary.expiringSoon > 0 ? "warning" : undefined} onClick={() => resetTo({ ...NO_FILTERS, stock: "EXPIRING" })} />
        <SummaryTile icon={Banknote} label="Stock value" value={summary ? formatRand(summary.stockValue) : undefined} onClick={() => resetTo({ ...NO_FILTERS, stock: "IN_STOCK" })} />
        <SummaryTile icon={AlertTriangle} label="Incomplete" hint="not ready to dispense" value={summary?.incomplete} tone={summary && summary.incomplete > 0 ? "warning" : undefined} onClick={() => resetTo({ ...NO_FILTERS, ready: "no" })} />
      </div>

      <Card className="mb-4 p-4">
        <div className="flex flex-wrap items-end gap-3">
          <SearchInput
            key={searchKey}
            label="Search products"
            placeholder="Search description, ICN, NSN, ECN, ATC or barcode"
            initialValue={filters.q}
            onSearch={(q) => set("q", q)}
            className="min-w-64 flex-1"
          />
          <FilterSelect label="Status" value={filters.status} onChange={(v) => set("status", v as YesNo)} options={[{ value: "yes", label: "Active" }, { value: "no", label: "Inactive" }]} allLabel="Active and inactive" />
          <FilterSelect label="At this clinic" value={filters.stocked} onChange={(v) => set("stocked", v as YesNo)} options={[{ value: "yes", label: "Stocked here" }, { value: "no", label: "Not stocked here" }]} />
          <FilterSelect label="Stock" value={filters.stock} onChange={(v) => set("stock", v as StockLevelFilter | "")} options={STOCK_FILTERS} />
          <FilterSelect label="Dispensing" value={filters.ready} onChange={(v) => set("ready", v as YesNo)} options={[{ value: "yes", label: "Ready" }, { value: "no", label: "Incomplete" }]} />
        </div>
        <div className="mt-3 grid grid-cols-2 gap-3 sm:grid-cols-4 xl:grid-cols-8">
          <FilterSelect label="Category" value={filters.categoryId} onChange={(v) => set("categoryId", v)} options={listOptions("CATEGORY")} />
          <FilterSelect label="Group 1" value={filters.group1Id} onChange={(v) => set("group1Id", v)} options={listOptions("GROUP_1")} />
          <FilterSelect label="Group 2" value={filters.group2Id} onChange={(v) => set("group2Id", v)} options={listOptions("GROUP_2")} />
          <FilterSelect label="Bin" value={filters.binLocationId} onChange={(v) => set("binLocationId", v)} options={listOptions("BIN_LOCATION")} />
          <FilterSelect label="Contract" value={filters.contractId} onChange={(v) => set("contractId", v)} options={listOptions("CONTRACT")} />
          <FilterSelect label="Order type" value={filters.orderType} onChange={(v) => set("orderType", v)} options={ORDER_TYPES} />
          <FilterSelect label="VEN" value={filters.ven} onChange={(v) => set("ven", v)} options={VEN_CLASSES} />
          <div className="flex items-end">
            {isFiltered && <Button variant="ghost" onClick={() => resetTo(NO_FILTERS)}>Clear filters</Button>}
          </div>
        </div>
      </Card>

      <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
        <p className="text-[13px] text-text-secondary" aria-live="polite">
          {list.data ? `${list.data.totalItems} ${list.data.totalItems === 1 ? "product" : "products"}` : " "}
          <span className="ml-3 hidden sm:inline">
            <span className="rounded bg-amber-50 px-1.5 py-0.5 text-amber-600">Short stock</span> = Min &gt; On hand
            <span className="ml-3 rounded bg-ink-100 px-1.5 py-0.5 text-ink-600">Overstock</span> = Max &lt; On hand
          </span>
        </p>
        <div className="relative flex items-center gap-3">
          <label className="flex items-center gap-2 text-[13px] text-text-secondary">
            Show
            <select
              value={size}
              onChange={(e) => {
                setSize(Number(e.target.value));
                setPage(0);
              }}
              className="h-9 rounded-md border border-border-strong bg-surface-raised px-2 text-[13.5px] text-text-primary"
            >
              {PAGE_SIZES.map((n) => <option key={n} value={n}>{n}</option>)}
            </select>
          </label>
          <Button variant="secondary" icon={<Columns3 className={ICON} aria-hidden />} aria-expanded={showColumns} onClick={() => setShowColumns((v) => !v)}>
            Columns
          </Button>
          {showColumns && (
            <fieldset className="absolute right-0 top-full z-20 mt-1 grid w-72 grid-cols-2 gap-1 rounded-lg border border-border-strong bg-surface-raised p-3 shadow-card">
              <legend className="sr-only">Columns to show</legend>
              {COLUMNS.map((c) => (
                <label key={c.key} className="flex min-h-8 items-center gap-2 text-[13px] text-text-primary">
                  <input type="checkbox" checked={columns.shown.has(c.key)} onChange={() => columns.toggle(c.key)} className="size-4 accent-brand-500" />
                  {c.header}
                </label>
              ))}
            </fieldset>
          )}
        </div>
      </div>

      <Card className={clsx("overflow-hidden p-0 transition-opacity", list.isPlaceholderData && "opacity-60")}>
        {list.isError ? (
          <ErrorState message={describeError(list.error, "The catalogue couldn't be loaded. Please try again.")} onRetry={() => void list.refetch()} />
        ) : facilitiesLoading || list.isLoading ? (
          <SkeletonRows rows={8} />
        ) : (list.data?.items.length ?? 0) === 0 ? (
          summary && summary.total > 0 ? (
            <EmptyState icon={SearchX} title="No matching products" description="Try another search or clear the filters." action={<Button variant="secondary" onClick={() => resetTo(NO_FILTERS)}>Clear search and filters</Button>} />
          ) : (
            <EmptyState
              icon={Boxes}
              title="The catalogue is empty"
              description="Import the master product list, or add the first product by hand."
              action={<Button onClick={() => setImporting(true)}>Import master list</Button>}
            />
          )
        ) : (
          <div className="overflow-x-auto">
            <table aria-label="Product catalogue" className="w-full min-w-[56rem] text-[13.5px]">
              <thead>
                <tr className="border-b border-border-subtle text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                  <th scope="col" className="min-w-[17rem] bg-surface-raised px-4 py-3 text-left sm:sticky sm:left-0 sm:z-10">Description</th>
                  {visible.map((c) => (
                    <th key={c.key} scope="col" className={clsx("whitespace-nowrap px-3 py-3", c.align === "right" ? "text-right" : "text-left")}>{c.header}</th>
                  ))}
                  <th scope="col" className="px-3 py-3 text-left">Stocked here</th>
                  <th scope="col" className="px-3 py-3"><span className="sr-only">Actions</span></th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border-subtle">
                {list.data!.items.map((row) => (
                  <tr key={row.id} className="group hover:bg-surface-sunken">
                    <td className="min-w-[17rem] max-w-[24rem] bg-surface-raised px-4 py-2.5 group-hover:bg-surface-sunken sm:sticky sm:left-0 sm:z-10">
                      <Link to={`/app/pharmacy/catalogue/${row.id}${facilityQuery}`} className="font-medium text-text-primary hover:text-brand-700 hover:underline">
                        {row.description}
                      </Link>
                      <div className="mt-0.5 flex flex-wrap gap-1.5">
                        {!row.active && <Tag tone="neutral">Inactive</Tag>}
                        {!row.dispensingReady && <Tag tone="warning">Incomplete</Tag>}
                        {row.schedule !== null && row.schedule >= 5 && <Tag tone="danger">{`Schedule ${row.schedule}`}</Tag>}
                      </div>
                    </td>
                    {visible.map((c) => (
                      <td key={c.key} className={clsx("whitespace-nowrap px-3 py-2.5", c.align === "right" && "text-right tabular-nums")}>{c.cell(row)}</td>
                    ))}
                    <td className="px-3 py-2.5">
                      <Switch
                        label={`${row.description} is stocked at ${facilityName}`}
                        checked={row.stocked}
                        disabled={!row.active || (stocking.isPending && stocking.variables?.row.id === row.id)}
                        onChange={(stocked) => toggleStocked(row, stocked)}
                      />
                    </td>
                    <td className="px-3 py-2.5 text-right">
                      <Link
                        to={`/app/pharmacy/catalogue/${row.id}${facilityQuery}`}
                        aria-label={`View and edit ${row.description}`}
                        title="View and edit"
                        className="inline-grid size-9 place-items-center rounded-md text-text-secondary hover:bg-surface-raised hover:text-brand-700 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
                      >
                        <Pencil className={ICON} aria-hidden />
                      </Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {list.data && (
          <PaginationFooter page={list.data.page} size={size} totalItems={list.data.totalItems} hasMore={list.data.hasMore} onPageChange={setPage} />
        )}
      </Card>

      <ImportMasterListDialog open={importing} facilityId={facilityId} facilityName={facilityName} onClose={() => setImporting(false)} />
      <StockingDialog
        row={stockingRow}
        facilityName={facilityName}
        lookups={lookups}
        saving={stocking.isPending}
        onCancel={() => setStockingRow(null)}
        onConfirm={(details) => stockingRow && stocking.mutate({ row: stockingRow, stocked: true, details })}
      />
    </div>
  );
}

function SummaryTile({ icon: Icon, label, value, hint, tone, onClick }: {
  icon: typeof Boxes; label: string; value: number | string | undefined; hint?: string; tone?: "warning"; onClick: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="flex items-start justify-between gap-3 rounded-xl border border-border-subtle bg-surface-raised p-4 text-left shadow-card transition-colors hover:border-brand-300 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
    >
      <span className="min-w-0">
        <span className="block truncate text-[12px] font-medium uppercase tracking-wide text-text-secondary">{label}</span>
        <span className={clsx("mt-1 block truncate font-mono text-[22px] font-medium leading-none tabular-nums", tone === "warning" ? "text-amber-600" : "text-text-primary")}>
          {value ?? "–"}
        </span>
        {hint && <span className="mt-1.5 block text-[12px] text-text-secondary">{hint}</span>}
      </span>
      <Icon className={clsx("size-5 shrink-0", tone === "warning" ? "text-amber-500" : "text-text-secondary")} aria-hidden />
    </button>
  );
}

function FilterSelect({ label, value, onChange, options, allLabel = "All" }: {
  label: string; value: string; onChange: (value: string) => void; options: Array<{ value: string; label: string }>; allLabel?: string;
}) {
  return (
    <label className="flex min-w-0 flex-col gap-1 text-[12px] font-medium text-text-secondary">
      {label}
      <select
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className={clsx(
          "h-10 w-full min-w-0 rounded-lg border bg-surface-raised px-2.5 text-[13.5px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100",
          value ? "border-brand-400" : "border-border-strong",
        )}
      >
        <option value="">{allLabel}</option>
        {options.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
      </select>
    </label>
  );
}

function Tag({ tone, children }: { tone: "neutral" | "warning" | "danger"; children: string }) {
  const tones = { neutral: "bg-ink-100 text-ink-600", warning: "bg-amber-50 text-amber-600", danger: "bg-danger-50 text-danger-600" };
  return <span className={clsx("rounded px-1.5 py-0.5 text-[11px] font-semibold", tones[tone])}>{children}</span>;
}
