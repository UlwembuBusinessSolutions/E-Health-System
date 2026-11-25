import { Link } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { ClipboardList } from "lucide-react";
import { listRequisitions } from "@/shared/api/pharmacyRequisitions";
import { StatusPill } from "@/shared/components/StatusPill";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { formatDate } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { STATUS_TONE, formatRands, statusText } from "@/pharmacy/requisitions/requisitionLabels";

/** Tshwane's demander Issues tab: the demander's requisitions and where each stands. */
export function DemanderIssues({ demanderId }: { demanderId: string }) {
  const filters = { demanderId, size: 50 };
  const requisitions = useQuery({ queryKey: pharmacyKeys.requisitions.list(filters), queryFn: () => listRequisitions(filters) });
  if (requisitions.isLoading) return <SkeletonRows rows={4} />;
  if (requisitions.isError) return <ErrorState message={describeError(requisitions.error)} onRetry={() => void requisitions.refetch()} />;
  const rows = requisitions.data?.items ?? [];
  if (rows.length === 0) {
    return (
      <EmptyState
        icon={ClipboardList}
        title="No requisitions yet"
        description="What this demander asks the store for, and what was issued to it, is listed here."
        action={<Link to={`/app/pharmacy/requisitions/new?demanderId=${demanderId}`} className="font-semibold text-text-accent hover:underline">Raise a requisition</Link>}
      />
    );
  }
  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[40rem] text-[13.5px]" aria-label="Requisitions">
        <thead>
          <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
            <th scope="col" className="py-2.5 pr-3">Requisition</th>
            <th scope="col" className="px-3 py-2.5">Created</th>
            <th scope="col" className="px-3 py-2.5 text-right">Items</th>
            <th scope="col" className="px-3 py-2.5 text-right">Value</th>
            <th scope="col" className="py-2.5 pl-3">Status</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-border-subtle">
          {rows.map((r) => (
            <tr key={r.id}>
              <td className="py-2.5 pr-3"><Link to={`/app/pharmacy/requisitions/${r.id}`} className="font-mono text-[12.5px] font-semibold text-text-accent hover:underline">{r.number}</Link></td>
              <td className="px-3 py-2.5">{formatDate(r.createdAt)}</td>
              <td className="px-3 py-2.5 text-right tabular-nums">{r.items}</td>
              <td className="px-3 py-2.5 text-right tabular-nums">{formatRands(r.value)}</td>
              <td className="py-2.5 pl-3"><StatusPill tone={STATUS_TONE[r.status]}>{statusText(r.status, r.restClosed)}</StatusPill></td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
