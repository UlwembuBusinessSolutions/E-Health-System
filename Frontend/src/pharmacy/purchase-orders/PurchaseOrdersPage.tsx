import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import clsx from "clsx";
import { Download, Plus, ShoppingCart } from "lucide-react";
import {
  getPurchaseOrderForm,
  listPurchaseOrders,
  type OrderType,
  type PurchaseOrderFilterStatus,
  type PurchaseOrderFilters,
  type PurchaseOrderRow,
} from "@/shared/api/pharmacyPurchaseOrders";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { StatusPill } from "@/shared/components/StatusPill";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { FilterChips } from "@/pharmacy/components/FilterChips";
import { PaginationFooter } from "@/pharmacy/components/PaginationFooter";
import { SearchInput } from "@/pharmacy/components/SearchInput";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { formatDate, formatDateTime } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { DELIVERY_LABEL, DELIVERY_TONE, ORDER_TYPES, ORDER_TYPE_LABEL, STATUS_LABEL, STATUS_TONE, formatRands, nextStep } from "./purchaseOrderLabels";
import { isoToday } from "./purchaseOrderForm";

const PAGE_SIZE = 25;
const CARDS: { status: PurchaseOrderFilterStatus | "ALL"; label: string }[] = [
  { status: "ALL", label: "All orders" },
  { status: "DRAFT", label: "Draft" },
  { status: "PENDING_APPROVAL", label: "Awaiting approval" },
  { status: "APPROVED", label: "Approved" },
  { status: "POSTED", label: "Posted" },
  { status: "AWAITING_DELIVERY", label: "Awaiting delivery" },
  { status: "DECLINED", label: "Declined" },
  { status: "CANCELLED", label: "Cancelled" },
];

type Range = "30" | "90" | "year" | "all";
const RANGES: { value: Range; label: string }[] = [
  { value: "30", label: "Last 30 days" },
  { value: "90", label: "Last 90 days" },
  { value: "year", label: "This year" },
  { value: "all", label: "All dates" },
];

function rangeStart(range: Range, today: string): string | undefined {
  if (range === "all") return undefined;
  if (range === "year") return `${today.slice(0, 4)}-01-01`;
  const date = new Date(`${today}T00:00:00`);
  date.setDate(date.getDate() - (Number(range) - 1));
  return isoToday(date);
}

function rowLink(row: PurchaseOrderRow): string {
  if (row.status === "DRAFT") return `/app/pharmacy/purchase-orders/${row.id}/edit`;
  if (nextStep(row) === "Receive") return `/app/pharmacy/purchase-orders/${row.id}/receive`;
  return `/app/pharmacy/purchase-orders/${row.id}`;
}

const CSV_COLUMNS = ["Order", "Created", "Clinic", "Supplier", "Supplier code", "Type", "Voucher", "Account", "Lines", "Total", "Status", "Delivery", "Posted"];

// Supplier names, vouchers and accounts are typed by people, so a cell that
// starts like a formula (=, +, -, @, tab, return) gets a leading apostrophe
// and a spreadsheet shows it as text instead of running it. Numbers stay numbers.
function csvCell(value: string | number | null): string {
  const raw = value === null ? "" : String(value);
  const text = typeof value === "string" && /^[=+\-@\t\r]/.test(raw) ? `'${raw}` : raw;
  return /[",\n\r]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text;
}

/** Pharmacy > Ordering & Receiving > Purchase orders: status cards, filters and every order of the person's clinics. */
export function PurchaseOrdersPage() {
  const navigate = useNavigate();
  const { showToast } = useToast();
  const [params, setParams] = useSearchParams();
  const today = isoToday();
  const facilityId = params.get("facilityId") ?? "";
  const supplierId = params.get("supplierId") ?? "";
  const orderType = (params.get("orderType") as OrderType | null) ?? undefined;
  const status = (params.get("status") as PurchaseOrderFilterStatus | null) ?? undefined;
  const range = (params.get("range") as Range | null) ?? (params.get("from") || params.get("to") ? null : "90");
  const from = range ? rangeStart(range, today) : params.get("from") ?? undefined;
  const to = range ? undefined : params.get("to") ?? undefined;
  const q = params.get("q") ?? "";
  const [page, setPage] = useState(0);
  const [exporting, setExporting] = useState(false);

  const form = useQuery({ queryKey: pharmacyKeys.purchaseOrders.form(""), queryFn: () => getPurchaseOrderForm(), staleTime: 5 * 60_000 });
  const clinicOptions = useQuery({
    queryKey: pharmacyKeys.purchaseOrders.form(facilityId),
    queryFn: () => getPurchaseOrderForm(facilityId),
    enabled: !!facilityId,
    staleTime: 60_000,
  });
  const filters: PurchaseOrderFilters = {
    facilityId: facilityId || undefined,
    supplierId: supplierId || undefined,
    orderType,
    status,
    from,
    to,
    q: q || undefined,
  };
  const orders = useQuery({
    queryKey: pharmacyKeys.purchaseOrders.list({ ...filters, page }),
    queryFn: () => listPurchaseOrders({ ...filters, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
  });

  function setParam(updates: Record<string, string | null>) {
    setPage(0);
    setParams((current) => {
      const next = new URLSearchParams(current);
      Object.entries(updates).forEach(([key, value]) => (value ? next.set(key, value) : next.delete(key)));
      return next;
    }, { replace: true });
  }

  async function exportCsv() {
    setExporting(true);
    try {
      const rows: PurchaseOrderRow[] = [];
      for (let p = 0; p < 50; p++) {
        const result = await listPurchaseOrders({ ...filters, page: p, size: 100 });
        rows.push(...result.items);
        if (!result.hasMore) break;
      }
      const lines = [CSV_COLUMNS.join(","), ...rows.map((r) => [
        r.number, formatDateTime(r.createdAt), r.clinic, r.supplier, r.supplierCode, r.orderType ? ORDER_TYPE_LABEL[r.orderType] : "",
        r.voucherNumber, r.account, r.lines, r.total.toFixed(2), STATUS_LABEL[r.status], DELIVERY_LABEL[r.deliveryStatus],
        r.postedAt ? formatDateTime(r.postedAt) : "",
      ].map(csvCell).join(","))];
      const url = URL.createObjectURL(new Blob([lines.join("\n")], { type: "text/csv;charset=utf-8" }));
      const link = document.createElement("a");
      link.href = url;
      link.download = `purchase-orders-${today}.csv`;
      link.click();
      URL.revokeObjectURL(url);
    } catch (error) {
      showToast(describeError(error, "The list couldn't be exported."), "error");
    } finally {
      setExporting(false);
    }
  }

  const data = orders.data;
  const rows = data?.items ?? [];
  const clinics = form.data?.clinics ?? [];
  const filtered = !!(q || status || supplierId || orderType || facilityId);
  // One clinic in view: its name on every row says nothing.
  const showClinic = !facilityId && clinics.length > 1;
  return (
    <div>
      <PageHeader
        title="Purchase orders"
        description="Orders to suppliers for your clinics: raise, approve, post, and follow until they arrive."
        action={
          <Button icon={<Plus className="size-4" aria-hidden />} onClick={() => navigate(`/app/pharmacy/purchase-orders/new${facilityId ? `?facilityId=${facilityId}` : ""}`)}>
            New purchase order
          </Button>
        }
      />

      <div className="mb-5 grid grid-cols-2 gap-3 sm:grid-cols-4 xl:grid-cols-8" role="group" aria-label="Purchase orders by status">
        {CARDS.map((card) => {
          const active = card.status === "ALL" ? !status : status === card.status;
          const count = data?.counts[card.status];
          return (
            <button
              key={card.status}
              type="button"
              aria-pressed={active}
              onClick={() => setParam({ status: card.status === "ALL" || active ? null : card.status })}
              className={clsx(
                "flex min-h-[84px] flex-col items-start justify-between gap-1 rounded-xl border bg-surface-raised px-4 py-3 text-left transition-colors",
                "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                active ? "border-brand-500 ring-2 ring-brand-200" : "border-border-subtle hover:border-border-strong",
              )}
            >
              <span className="text-[11.5px] font-semibold uppercase tracking-wide text-text-secondary">{card.label}</span>
              <span className={clsx(
                "font-mono text-[24px] font-medium leading-none tabular-nums",
                card.status === "PENDING_APPROVAL" && (count ?? 0) > 0 ? "text-warning-600" : "text-text-primary",
              )}>
                {count ?? "–"}
              </span>
            </button>
          );
        })}
      </div>

      <Card className="mb-4 flex flex-col gap-4 p-4">
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <Select
            label="Clinic"
            value={facilityId}
            onChange={(e) => setParam({ facilityId: e.target.value || null, supplierId: null })}
            options={[{ value: "", label: clinics.length > 1 ? "All my clinics" : "My clinic" }, ...clinics.map((c) => ({ value: c.id, label: c.active ? c.name : `${c.name} (closed)` }))]}
          />
          <Select
            label="Supplier"
            value={supplierId}
            disabled={!facilityId}
            hint={facilityId ? undefined : "Choose a clinic to filter by supplier"}
            onChange={(e) => setParam({ supplierId: e.target.value || null })}
            options={[{ value: "", label: "All suppliers" }, ...(clinicOptions.data?.clinic?.suppliers ?? []).map((s) => ({ value: s.id, label: s.code ? `${s.name} · ${s.code}` : s.name }))]}
          />
          <Select
            label="Order type"
            value={orderType ?? ""}
            onChange={(e) => setParam({ orderType: e.target.value || null })}
            options={[{ value: "", label: "All order types" }, ...ORDER_TYPES.map((t) => ({ value: t, label: ORDER_TYPE_LABEL[t] }))]}
          />
          {/* Headed like the dropdowns beside it, so the box lines up with theirs instead of stretching to the row. */}
          <div className="flex flex-col gap-1.5">
            <span className="text-[13px] font-medium text-text-primary" aria-hidden>Search</span>
            <SearchInput key={q} label="Search" placeholder="PO number, voucher or supplier" initialValue={q} onSearch={(value) => setParam({ q: value || null })} />
          </div>
        </div>
        <div className="flex flex-wrap items-end gap-x-6 gap-y-3">
          <FilterChips<Range>
            label="Created"
            value={range}
            onChange={(value) => setParam({ range: value ?? "all", from: null, to: null })}
            options={RANGES}
          />
          <div className="flex flex-wrap items-end gap-3">
            <Input label="From" type="date" value={from ?? ""} max={to ?? today} onChange={(e) => setParam({ range: null, from: e.target.value || null, to: to ?? null })} />
            <Input label="To" type="date" value={to ?? ""} min={from} onChange={(e) => setParam({ range: null, to: e.target.value || null, from: from ?? null })} />
          </div>
        </div>
      </Card>

      <Card className="p-0">
        {orders.isError ? (
          <ErrorState message={describeError(orders.error)} onRetry={() => void orders.refetch()} />
        ) : orders.isLoading ? (
          <SkeletonRows rows={6} />
        ) : rows.length === 0 ? (
          <EmptyState
            icon={ShoppingCart}
            title={filtered ? "No purchase orders match" : "No purchase orders yet"}
            description={filtered ? "Try another filter, a wider date range, or clear the search." : "Order stock from a supplier with a purchase order. A pharmacist approves it before it goes out."}
            action={!filtered && <Button icon={<Plus className="size-4" aria-hidden />} onClick={() => navigate("/app/pharmacy/purchase-orders/new")}>New purchase order</Button>}
          />
        ) : (
          <>
            <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border-subtle px-4 py-3">
              <p className="text-[13px] text-text-secondary" aria-live="polite">
                {data?.total === 1 ? "1 order" : `${data?.total ?? 0} orders`}
                {from ? ` · from ${formatDate(from)}` : ""}{to ? ` to ${formatDate(to)}` : ""}
              </p>
              <Button variant="secondary" size="md" icon={<Download className="size-4" aria-hidden />} loading={exporting} onClick={() => void exportCsv()}>
                Export CSV
              </Button>
            </div>
            {/* relative: keeps the sr-only column headings inside this box, so a wide table scrolls here, not the page. */}
            <div className="relative overflow-x-auto">
              <table className={clsx("w-full text-[13.5px]", showClinic ? "min-w-[68rem]" : "min-w-[60rem]")} aria-label="Purchase orders">
                <thead>
                  <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                    <th scope="col" className="px-4 py-3">Order</th>
                    <th scope="col" className="px-3 py-3">Supplier</th>
                    {showClinic && <th scope="col" className="px-3 py-3">Clinic</th>}
                    <th scope="col" className="px-3 py-3">Type · voucher</th>
                    <th scope="col" className="px-3 py-3 text-right">Lines</th>
                    <th scope="col" className="px-3 py-3 text-right">Total</th>
                    <th scope="col" className="px-3 py-3">Status</th>
                    <th scope="col" className="px-3 py-3">Delivery</th>
                    <th scope="col" className="px-4 py-3 text-right"><span className="sr-only">Next step</span></th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border-subtle">
                  {rows.map((row) => (
                    <tr key={row.id} className="hover:bg-surface-sunken">
                      <td className="px-4 py-2.5">
                        <Link to={`/app/pharmacy/purchase-orders/${row.id}`} className="font-mono text-[12.5px] font-semibold text-text-accent hover:underline">{row.number}</Link>
                        <span className="block text-[12px] text-text-secondary">{formatDateTime(row.createdAt)} · {row.createdByName}</span>
                      </td>
                      <td className="px-3 py-2.5">
                        <span className="font-medium text-text-primary">{row.supplier}</span>
                        {row.supplierCode && <span className="block font-mono text-[12px] text-text-secondary">{row.supplierCode}</span>}
                      </td>
                      {showClinic && <td className="px-3 py-2.5">{row.clinic}</td>}
                      <td className="px-3 py-2.5">
                        {row.orderType ? ORDER_TYPE_LABEL[row.orderType] : <span className="text-text-secondary">Not chosen</span>}
                        <span className="block whitespace-nowrap font-mono text-[12px] text-text-secondary">{row.voucherNumber ?? "No voucher yet"}</span>
                      </td>
                      <td className="px-3 py-2.5 text-right tabular-nums">{row.lines}</td>
                      <td className="whitespace-nowrap px-3 py-2.5 text-right font-medium tabular-nums">{formatRands(row.total)}</td>
                      <td className="px-3 py-2.5"><StatusPill tone={STATUS_TONE[row.status]}>{STATUS_LABEL[row.status]}</StatusPill></td>
                      <td className="px-3 py-2.5">
                        {row.deliveryStatus === "NOT_DUE"
                          ? <span className="text-[12.5px] text-text-secondary">—</span>
                          : <StatusPill tone={DELIVERY_TONE[row.deliveryStatus]}>{DELIVERY_LABEL[row.deliveryStatus]}</StatusPill>}
                      </td>
                      <td className="px-4 py-2.5 text-right">
                        <Link to={rowLink(row)} className="inline-flex min-h-9 items-center whitespace-nowrap rounded-lg border border-border-strong bg-surface-raised px-3 text-[13px] font-semibold text-text-primary hover:bg-surface-sunken focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400">
                          {nextStep(row)}
                        </Link>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <PaginationFooter page={page} size={PAGE_SIZE} totalItems={data?.total ?? 0} hasMore={data?.hasMore ?? false} onPageChange={setPage} />
          </>
        )}
      </Card>
    </div>
  );
}
