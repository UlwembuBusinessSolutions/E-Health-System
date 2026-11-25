import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import clsx from "clsx";
import { PackageCheck, Truck } from "lucide-react";
import { getPurchaseOrderForm, listPurchaseOrders, type PurchaseOrderFilterStatus } from "@/shared/api/pharmacyPurchaseOrders";
import { listGrns, type GrnStatusFilter } from "@/shared/api/pharmacyReceivingOrders";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { StatusPill } from "@/shared/components/StatusPill";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { PaginationFooter } from "@/pharmacy/components/PaginationFooter";
import { SearchInput } from "@/pharmacy/components/SearchInput";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { formatDate, formatDateTime } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { DELIVERY_LABEL, DELIVERY_TONE, formatRands } from "@/pharmacy/purchase-orders/purchaseOrderLabels";

const PAGE_SIZE = 25;

type ToReceive = Extract<PurchaseOrderFilterStatus, "AWAITING_DELIVERY" | "OVERDUE" | "PART_RECEIVED">;
const DUE_CARDS: { status: ToReceive; label: string; hint: string }[] = [
  { status: "AWAITING_DELIVERY", label: "To receive", hint: "Posted, still owed" },
  { status: "OVERDUE", label: "Overdue", hint: "Past the expected date" },
  { status: "PART_RECEIVED", label: "Part received", hint: "Some of it arrived" },
];
const GRN_CARDS: { status: GrnStatusFilter; label: string }[] = [
  { status: "ALL", label: "All GRNs" },
  { status: "POSTED", label: "Posted" },
  { status: "REVERSED", label: "Reversed" },
];

/**
 * Pharmacy > Ordering & Receiving > Receive orders: what is due to arrive
 * against posted purchase orders, and the GRNs that received it.
 */
export function ReceiveOrdersPage() {
  const [params, setParams] = useSearchParams();
  const tab = params.get("tab") === "grns" ? "grns" : "due";
  const facilityId = params.get("facilityId") ?? "";
  const q = params.get("q") ?? "";
  const form = useQuery({ queryKey: pharmacyKeys.purchaseOrders.form(""), queryFn: () => getPurchaseOrderForm(), staleTime: 5 * 60_000 });
  const clinics = form.data?.clinics ?? [];

  function setParam(updates: Record<string, string | null>) {
    setParams((current) => {
      const next = new URLSearchParams(current);
      Object.entries(updates).forEach(([key, value]) => (value ? next.set(key, value) : next.delete(key)));
      return next;
    }, { replace: true });
  }

  return (
    <div>
      <PageHeader title="Receive orders" description="Deliveries due against posted purchase orders, and the GRNs that put them on the shelf." />
      <div role="tablist" aria-label="Receive orders" className="mb-5 inline-flex rounded-xl border border-border-subtle bg-surface-sunken p-1">
        {([["due", "To receive"], ["grns", "GRNs"]] as const).map(([key, label]) => (
          <button key={key} type="button" role="tab" aria-selected={tab === key}
            onClick={() => setParam({ tab: key === "due" ? null : key, status: null, from: null, to: null })}
            className={clsx("min-h-10 rounded-lg px-4 text-[14px] font-semibold transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
              tab === key ? "bg-surface-raised text-text-primary shadow-sm" : "text-text-secondary hover:text-text-primary")}>
            {label}
          </button>
        ))}
      </div>
      <Card className="mb-4 grid grid-cols-1 gap-3 p-4 sm:grid-cols-2 lg:grid-cols-3">
        <Select label="Clinic" value={facilityId} onChange={(e) => setParam({ facilityId: e.target.value || null })}
          options={[{ value: "", label: clinics.length > 1 ? "All my clinics" : "My clinic" }, ...clinics.map((c) => ({ value: c.id, label: c.active ? c.name : `${c.name} (closed)` }))]} />
        <div className="flex flex-col gap-1.5 lg:col-span-2">
          <span className="text-[13px] font-medium text-text-primary" aria-hidden>Search</span>
          <SearchInput key={`${tab}-${q}`} label="Search" initialValue={q} onSearch={(value) => setParam({ q: value || null })}
            placeholder={tab === "due" ? "PO number, voucher or supplier" : "GRN, PO number, voucher, invoice or supplier"} />
        </div>
      </Card>
      {tab === "due"
        ? <DueOrders facilityId={facilityId} q={q} status={(params.get("status") as ToReceive | null) ?? "AWAITING_DELIVERY"} showClinic={!facilityId && clinics.length > 1}
            onStatus={(status) => setParam({ status: status === "AWAITING_DELIVERY" ? null : status })} />
        : <GrnList facilityId={facilityId} q={q} status={(params.get("status") as GrnStatusFilter | null) ?? "ALL"} from={params.get("from") ?? ""} to={params.get("to") ?? ""}
            showClinic={!facilityId && clinics.length > 1} onParam={setParam} />}
    </div>
  );
}

function StatusCards<T extends string>({ cards, active, counts, onPick, label }: {
  cards: { status: T; label: string; hint?: string }[];
  active: T;
  counts: Partial<Record<T, number>> | undefined;
  onPick: (status: T) => void;
  label: string;
}) {
  return (
    <div className="mb-4 grid grid-cols-1 gap-3 sm:grid-cols-3" role="group" aria-label={label}>
      {cards.map((card) => (
        <button key={card.status} type="button" aria-pressed={active === card.status} onClick={() => onPick(card.status)}
          className={clsx("flex min-h-[84px] flex-col items-start justify-between gap-1 rounded-xl border bg-surface-raised px-4 py-3 text-left transition-colors",
            "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
            active === card.status ? "border-brand-500 ring-2 ring-brand-200" : "border-border-subtle hover:border-border-strong")}>
          <span className="text-[11.5px] font-semibold uppercase tracking-wide text-text-secondary">{card.label}</span>
          <span className={clsx("font-mono text-[24px] font-medium leading-none tabular-nums",
            card.status === "OVERDUE" && (counts?.[card.status] ?? 0) > 0 ? "text-critical-600" : "text-text-primary")}>
            {counts?.[card.status] ?? "–"}
          </span>
          {card.hint && <span className="text-[12px] text-text-secondary">{card.hint}</span>}
        </button>
      ))}
    </div>
  );
}

function DueOrders({ facilityId, q, status, showClinic, onStatus }: {
  facilityId: string; q: string; status: ToReceive; showClinic: boolean; onStatus: (status: ToReceive) => void;
}) {
  const [page, setPage] = useState(0);
  const filters = { facilityId: facilityId || undefined, q: q || undefined, status, page, size: PAGE_SIZE };
  const orders = useQuery({ queryKey: pharmacyKeys.purchaseOrders.list(filters), queryFn: () => listPurchaseOrders(filters), placeholderData: keepPreviousData });
  const rows = orders.data?.items ?? [];
  return (
    <>
      <StatusCards cards={DUE_CARDS} active={status} counts={orders.data?.counts} label="Orders to receive"
        onPick={(s) => { setPage(0); onStatus(s); }} />
      <Card className="p-0">
        {orders.isError ? <ErrorState message={describeError(orders.error)} onRetry={() => void orders.refetch()} />
          : orders.isLoading ? <SkeletonRows rows={6} />
          : rows.length === 0 ? (
            <EmptyState icon={Truck} title={q || status !== "AWAITING_DELIVERY" ? "No orders match" : "Nothing to receive"}
              description={q || status !== "AWAITING_DELIVERY" ? "Try another card or clear the search." : "Posted purchase orders still owed a delivery show here."} />
          ) : (
            <>
              <div className="relative overflow-x-auto">
                <table className={clsx("w-full text-[13.5px]", showClinic ? "min-w-[60rem]" : "min-w-[52rem]")} aria-label="Orders to receive">
                  <thead>
                    <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                      <th scope="col" className="px-4 py-3">Order</th>
                      <th scope="col" className="px-3 py-3">Supplier</th>
                      {showClinic && <th scope="col" className="px-3 py-3">Clinic</th>}
                      <th scope="col" className="px-3 py-3">Voucher</th>
                      <th scope="col" className="px-3 py-3">Expected</th>
                      <th scope="col" className="px-3 py-3 text-right">Packs owed</th>
                      <th scope="col" className="px-3 py-3">Delivery</th>
                      <th scope="col" className="px-4 py-3 text-right"><span className="sr-only">Receive</span></th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-border-subtle">
                    {rows.map((row) => (
                      <tr key={row.id} className="hover:bg-surface-sunken">
                        <td className="px-4 py-2.5">
                          <Link to={`/app/pharmacy/purchase-orders/${row.id}`} className="font-mono text-[12.5px] font-semibold text-text-accent hover:underline">{row.number}</Link>
                          <span className="block text-[12px] text-text-secondary">{row.postedAt ? `Posted ${formatDateTime(row.postedAt)}` : ""}</span>
                        </td>
                        <td className="px-3 py-2.5">
                          <span className="font-medium text-text-primary">{row.supplier}</span>
                          {row.supplierCode && <span className="block font-mono text-[12px] text-text-secondary">{row.supplierCode}</span>}
                        </td>
                        {showClinic && <td className="px-3 py-2.5">{row.clinic}</td>}
                        <td className="px-3 py-2.5 font-mono text-[12.5px]">{row.voucherNumber ?? "—"}</td>
                        <td className="px-3 py-2.5">
                          {row.expectedDelivery ? formatDate(row.expectedDelivery) : <span className="text-text-secondary">Not set</span>}
                          {row.overdue && <span className="mt-0.5 block"><StatusPill tone="danger">Overdue</StatusPill></span>}
                        </td>
                        <td className="px-3 py-2.5 text-right font-semibold tabular-nums">{row.owedPacks}</td>
                        <td className="px-3 py-2.5"><StatusPill tone={DELIVERY_TONE[row.deliveryStatus]}>{DELIVERY_LABEL[row.deliveryStatus]}</StatusPill></td>
                        <td className="px-4 py-2.5 text-right">
                          <Link to={`/app/pharmacy/purchase-orders/${row.id}/receive`}
                            className="inline-flex min-h-9 items-center gap-1.5 whitespace-nowrap rounded-lg bg-brand-600 px-3 text-[13px] font-semibold text-white hover:bg-brand-700 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400">
                            <PackageCheck className="size-4" aria-hidden />Receive
                          </Link>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <PaginationFooter page={page} size={PAGE_SIZE} totalItems={orders.data?.total ?? 0} hasMore={orders.data?.hasMore ?? false} onPageChange={setPage} />
            </>
          )}
      </Card>
    </>
  );
}

function GrnList({ facilityId, q, status, from, to, showClinic, onParam }: {
  facilityId: string; q: string; status: GrnStatusFilter; from: string; to: string; showClinic: boolean;
  onParam: (updates: Record<string, string | null>) => void;
}) {
  const [page, setPage] = useState(0);
  const filters = { facilityId: facilityId || undefined, q: q || undefined, status, from: from || undefined, to: to || undefined, page, size: PAGE_SIZE };
  const grns = useQuery({ queryKey: pharmacyKeys.grns.list(filters), queryFn: () => listGrns(filters), placeholderData: keepPreviousData });
  const rows = grns.data?.items ?? [];
  return (
    <>
      <StatusCards cards={GRN_CARDS} active={status} counts={grns.data?.counts} label="GRNs by status"
        onPick={(s) => { setPage(0); onParam({ status: s === "ALL" ? null : s }); }} />
      <Card className="mb-4 flex flex-wrap items-end gap-3 p-4">
        <Input label="Received from" type="date" value={from} max={to || undefined} onChange={(e) => { setPage(0); onParam({ from: e.target.value || null }); }} />
        <Input label="To" type="date" value={to} min={from || undefined} onChange={(e) => { setPage(0); onParam({ to: e.target.value || null }); }} />
        <p className="pb-2 text-[13px] text-text-secondary">Posted value in view: <span className="font-semibold text-text-primary">{formatRands(grns.data?.postedValue ?? 0)}</span></p>
      </Card>
      <Card className="p-0">
        {grns.isError ? <ErrorState message={describeError(grns.error)} onRetry={() => void grns.refetch()} />
          : grns.isLoading ? <SkeletonRows rows={6} />
          : rows.length === 0 ? (
            <EmptyState icon={PackageCheck} title={q || status !== "ALL" || from || to ? "No GRNs match" : "No GRNs yet"}
              description={q || status !== "ALL" || from || to ? "Try another filter or clear the search." : "Receive a delivery against a posted purchase order and its GRN shows here."} />
          ) : (
            <>
              <div className="relative overflow-x-auto">
                <table className={clsx("w-full text-[13.5px]", showClinic ? "min-w-[64rem]" : "min-w-[56rem]")} aria-label="GRNs">
                  <thead>
                    <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                      <th scope="col" className="px-4 py-3">GRN</th>
                      <th scope="col" className="px-3 py-3">Order · voucher</th>
                      <th scope="col" className="px-3 py-3">Supplier</th>
                      {showClinic && <th scope="col" className="px-3 py-3">Clinic</th>}
                      <th scope="col" className="px-3 py-3">Invoice</th>
                      <th scope="col" className="px-3 py-3 text-right">Packs kept</th>
                      <th scope="col" className="px-3 py-3 text-right">Value</th>
                      <th scope="col" className="px-4 py-3">Status</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-border-subtle">
                    {rows.map((row) => (
                      <tr key={row.id} className="hover:bg-surface-sunken">
                        <td className="px-4 py-2.5">
                          <Link to={`/app/pharmacy/grns/${row.id}`} className="font-mono text-[12.5px] font-semibold text-text-accent hover:underline">{row.number}</Link>
                          <span className="block text-[12px] text-text-secondary">{formatDateTime(row.receivedAt)} · {row.receivedByName}</span>
                        </td>
                        <td className="px-3 py-2.5">
                          <Link to={`/app/pharmacy/purchase-orders/${row.orderId}`} className="font-mono text-[12.5px] text-text-accent hover:underline">{row.orderNumber}</Link>
                          <span className="block font-mono text-[12px] text-text-secondary">{row.voucherNumber ?? "—"}</span>
                        </td>
                        <td className="px-3 py-2.5">
                          <span className="font-medium text-text-primary">{row.supplier}</span>
                          {row.supplierCode && <span className="block font-mono text-[12px] text-text-secondary">{row.supplierCode}</span>}
                        </td>
                        {showClinic && <td className="px-3 py-2.5">{row.clinic}</td>}
                        <td className="px-3 py-2.5 font-mono text-[12.5px]">{row.invoiceNumber ?? "—"}</td>
                        <td className="px-3 py-2.5 text-right tabular-nums">
                          {row.packs}
                          {row.rejectedPacks > 0 && <span className="block text-[12px] font-medium text-critical-600">{row.rejectedPacks} rejected</span>}
                        </td>
                        <td className={clsx("whitespace-nowrap px-3 py-2.5 text-right font-medium tabular-nums", row.reversed && "text-text-secondary line-through")}>{formatRands(row.value)}</td>
                        <td className="px-4 py-2.5">{row.reversed ? <StatusPill tone="danger">Reversed</StatusPill> : <StatusPill tone="success">Posted</StatusPill>}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <PaginationFooter page={page} size={PAGE_SIZE} totalItems={grns.data?.total ?? 0} hasMore={grns.data?.hasMore ?? false} onPageChange={setPage} />
            </>
          )}
      </Card>
    </>
  );
}
