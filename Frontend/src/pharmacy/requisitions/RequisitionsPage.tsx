import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import clsx from "clsx";
import { ClipboardList, Plus } from "lucide-react";
import { getFacilities } from "@/shared/api/facilities";
import { listDemanders } from "@/shared/api/pharmacyDemanders";
import {
  listRequisitions,
  type RequisitionRow,
  type RequisitionStatus,
  type RequisitionView,
} from "@/shared/api/pharmacyRequisitions";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { StatusPill } from "@/shared/components/StatusPill";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { FilterChips } from "@/pharmacy/components/FilterChips";
import { PaginationFooter } from "@/pharmacy/components/PaginationFooter";
import { SearchInput } from "@/pharmacy/components/SearchInput";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { formatDate, formatDateTime, pluralise } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { PRIORITY_LABEL, PRIORITY_TONE, STATUS_TONE, formatRands, nextStep, statusText } from "./requisitionLabels";

const PAGE_SIZE = 25;
const CARDS: { status: RequisitionStatus; label: string }[] = [
  { status: "DRAFT", label: "Draft" },
  { status: "SUBMITTED", label: "Awaiting approval" },
  { status: "APPROVED", label: "To issue" },
  { status: "PART_ISSUED", label: "Part-issued" },
  { status: "ISSUED", label: "Issued" },
  { status: "DECLINED", label: "Declined" },
];

function rowLink(row: RequisitionRow): string {
  if (row.status === "DRAFT") return `/app/pharmacy/requisitions/${row.id}/edit`;
  if (row.status === "APPROVED" || row.status === "PART_ISSUED") return `/app/pharmacy/requisitions/${row.id}/issue`;
  return `/app/pharmacy/requisitions/${row.id}`;
}

function waited(row: RequisitionRow): string {
  return row.decidedAt ? `approved ${formatDateTime(row.decidedAt)}` : "";
}

/** Pharmacy > Ordering & Receiving > Requisitions: Tshwane's Requisition list, its status cards and Pending Issue Queue. */
export function RequisitionsPage() {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const facilityId = params.get("facilityId") ?? "";
  const demanderId = params.get("demanderId") ?? "";
  const view = (params.get("view") as RequisitionView | null) ?? "all";
  const status = (params.get("status") as RequisitionStatus | null) ?? undefined;
  const [q, setQ] = useState("");
  const [page, setPage] = useState(0);

  const facilities = useQuery({ queryKey: ["facilities"], queryFn: getFacilities, staleTime: 5 * 60_000 });
  const demanders = useQuery({
    queryKey: pharmacyKeys.demanders.list({ clinicId: facilityId || undefined, status: "all" }),
    queryFn: () => listDemanders({ clinicId: facilityId || undefined, status: "all" }),
  });
  const filters = { facilityId: facilityId || undefined, demanderId: demanderId || undefined, view, status, q: q || undefined, page, size: PAGE_SIZE };
  const requisitions = useQuery({ queryKey: pharmacyKeys.requisitions.list(filters), queryFn: () => listRequisitions(filters), placeholderData: keepPreviousData });

  function setParam(key: string, value: string | null) {
    setPage(0);
    setParams((current) => {
      const next = new URLSearchParams(current);
      if (value) next.set(key, value);
      else next.delete(key);
      return next;
    }, { replace: true });
  }

  const data = requisitions.data;
  const rows = data?.items ?? [];
  return (
    <div>
      <PageHeader
        title="Requisitions"
        description="Stock that wards, rooms and sub-pharmacies ask for from the clinic's store."
        action={
          <Button icon={<Plus className="size-4" aria-hidden />} onClick={() => navigate(`/app/pharmacy/requisitions/new${demanderId ? `?demanderId=${demanderId}` : ""}`)}>
            New requisition
          </Button>
        }
      />

      <div className="mb-4">
        <FilterChips<RequisitionView>
          label="Show"
          value={view}
          onChange={(v) => setParam("view", v && v !== "all" ? v : null)}
          options={[
            { value: "review", label: `To review · ${data?.counts.SUBMITTED ?? 0}` },
            { value: "issue", label: `To issue · ${(data?.counts.APPROVED ?? 0) + (data?.counts.PART_ISSUED ?? 0)}` },
            { value: "mine", label: "Raised by me" },
            { value: "all", label: "All" },
          ]}
        />
      </div>

      <Card className="mb-4 grid grid-cols-1 gap-3 p-4 sm:grid-cols-2 lg:grid-cols-3">
        <Select
          label="Store clinic"
          value={facilityId}
          onChange={(e) => setParam("facilityId", e.target.value || null)}
          options={[{ value: "", label: "All clinics" }, ...(facilities.data ?? []).map((f) => ({ value: f.id, label: f.name }))]}
        />
        <Select
          label="Demander"
          value={demanderId}
          onChange={(e) => setParam("demanderId", e.target.value || null)}
          options={[{ value: "", label: "All demanders" }, ...(demanders.data ?? []).map((d) => ({ value: d.id, label: `${d.name} · ${d.code}` }))]}
        />
        <SearchInput label="Search requisitions" placeholder="Number, demander, person or product" onSearch={(value) => { setPage(0); setQ(value); }} />
      </Card>

      <div className="mb-5 grid grid-cols-2 gap-3 sm:grid-cols-3 xl:grid-cols-6" role="group" aria-label="Requisitions by status">
        {CARDS.map((card) => {
          const active = status === card.status;
          return (
            <button
              key={card.status}
              type="button"
              aria-pressed={active}
              onClick={() => setParam("status", active ? null : card.status)}
              className={clsx(
                "flex min-h-[84px] flex-col items-start gap-1 rounded-xl border bg-surface-raised px-4 py-3 text-left transition-colors",
                "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                active ? "border-brand-500 ring-2 ring-brand-200" : "border-border-subtle hover:border-border-strong",
              )}
            >
              <span className="text-[11.5px] font-semibold uppercase tracking-wide text-text-secondary">{card.label}</span>
              <span className="font-mono text-[24px] font-medium leading-none text-text-primary tabular-nums">{data?.counts[card.status] ?? "–"}</span>
            </button>
          );
        })}
      </div>

      {(data?.queue.length ?? 0) > 0 && (
        <section aria-labelledby="queue-heading" className="mb-5 rounded-2xl border border-warning-500/30 bg-warning-50/40 p-4 sm:p-5">
          <div className="mb-3 flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 id="queue-heading" className="text-[15px] font-semibold text-text-primary">Ready to issue · {data!.queue.length}</h2>
              <p className="text-[13px] text-text-secondary">Emergency first, then urgent, then the longest waiting.</p>
            </div>
            <Button size="md" onClick={() => navigate(`/app/pharmacy/requisitions/${data!.queue[0].id}/issue`)}>
              Issue next: {data!.queue[0].number}
            </Button>
          </div>
          <ul className="grid grid-cols-1 gap-2.5 sm:grid-cols-2 xl:grid-cols-4">
            {data!.queue.map((row) => (
              <li key={row.id}>
                <Link
                  to={`/app/pharmacy/requisitions/${row.id}/issue`}
                  className="flex h-full flex-col gap-1 rounded-xl border border-border-subtle bg-surface-raised px-3.5 py-3 hover:border-border-strong focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
                >
                  <span className="flex items-center justify-between gap-2">
                    <span className="font-mono text-[12.5px] font-semibold text-text-primary">{row.number}</span>
                    <StatusPill tone={PRIORITY_TONE[row.priority]}>{PRIORITY_LABEL[row.priority]}</StatusPill>
                  </span>
                  <span className="text-[13.5px] font-semibold text-text-primary">{row.demanderName}</span>
                  <span className="text-[12.5px] text-text-secondary">
                    {row.status === "PART_ISSUED" ? `Part-issued · ${pluralise(row.owedLines, "line")} still owed` : pluralise(row.items, "item")}
                    {waited(row) && ` · ${waited(row)}`}
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        </section>
      )}

      <Card className="p-0">
        {requisitions.isError ? (
          <ErrorState message={describeError(requisitions.error)} onRetry={() => void requisitions.refetch()} />
        ) : requisitions.isLoading ? (
          <SkeletonRows rows={6} />
        ) : rows.length === 0 ? (
          <EmptyState
            icon={ClipboardList}
            title={q || status || view !== "all" ? "No requisitions match" : "No requisitions yet"}
            description={q || status || view !== "all" ? "Try another filter or search." : "A ward or room asks the store for stock with a requisition."}
            action={!q && !status && view === "all" && <Button icon={<Plus className="size-4" aria-hidden />} onClick={() => navigate("/app/pharmacy/requisitions/new")}>New requisition</Button>}
          />
        ) : (
          <>
            <div className="overflow-x-auto">
              <table className="w-full min-w-[64rem] text-[13.5px]" aria-label="Requisitions">
                <thead>
                  <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                    <th scope="col" className="px-4 py-3">Requisition</th>
                    <th scope="col" className="px-3 py-3">Demander</th>
                    <th scope="col" className="px-3 py-3 text-right">Items</th>
                    <th scope="col" className="px-3 py-3 text-right">Value</th>
                    <th scope="col" className="px-3 py-3">Priority</th>
                    <th scope="col" className="px-3 py-3">Required by</th>
                    <th scope="col" className="px-3 py-3">Requested by</th>
                    <th scope="col" className="px-3 py-3">Status</th>
                    <th scope="col" className="px-4 py-3 text-right">Next step</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border-subtle">
                  {rows.map((row) => {
                    const overdue = (row.status === "APPROVED" || row.status === "PART_ISSUED" || row.status === "SUBMITTED")
                      && row.requiredBy < new Date().toISOString().slice(0, 10);
                    return (
                      <tr key={row.id} className="hover:bg-surface-sunken">
                        <td className="px-4 py-2.5">
                          <Link to={`/app/pharmacy/requisitions/${row.id}`} className="font-mono text-[12.5px] font-semibold text-text-accent hover:underline">{row.number}</Link>
                          <span className="block text-[12px] text-text-secondary">{formatDateTime(row.createdAt)}</span>
                        </td>
                        <td className="px-3 py-2.5"><span className="font-medium text-text-primary">{row.demanderName}</span><span className="block text-[12px] text-text-secondary">{row.demanderCode}</span></td>
                        <td className="px-3 py-2.5 text-right tabular-nums">{row.items}</td>
                        <td className="px-3 py-2.5 text-right tabular-nums">{formatRands(row.value)}</td>
                        <td className="px-3 py-2.5"><StatusPill tone={PRIORITY_TONE[row.priority]}>{PRIORITY_LABEL[row.priority]}</StatusPill></td>
                        <td className={clsx("px-3 py-2.5 tabular-nums", overdue && "font-semibold text-warning-600")}>
                          {formatDate(row.requiredBy)}{overdue && " · overdue"}
                        </td>
                        <td className="px-3 py-2.5">{row.requestedByName}</td>
                        <td className="px-3 py-2.5">
                          <StatusPill tone={STATUS_TONE[row.status]}>
                            {row.status === "PART_ISSUED" ? `Part-issued · ${pluralise(row.owedLines, "line")} owed` : statusText(row.status, row.restClosed)}
                          </StatusPill>
                        </td>
                        <td className="px-4 py-2.5 text-right">
                          <Link to={rowLink(row)} className="inline-flex min-h-9 items-center rounded-lg border border-border-strong bg-surface-raised px-3 text-[13px] font-semibold text-text-primary hover:bg-surface-sunken">
                            {nextStep(row)}
                          </Link>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
            <PaginationFooter page={page} size={PAGE_SIZE} totalItems={data?.total ?? 0} hasMore={(page + 1) * PAGE_SIZE < (data?.total ?? 0)} onPageChange={setPage} />
          </>
        )}
      </Card>
    </div>
  );
}
