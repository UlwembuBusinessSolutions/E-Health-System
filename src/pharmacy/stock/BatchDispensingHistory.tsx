import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { getBatchDispensingHistory } from "@/shared/api/pharmacyStock";
import { describeError } from "../lib/problem";

const PAGE_SIZE = 25;

export function BatchDispensingHistory({ batchId, lotNumber }: { batchId: string; lotNumber: string }) {
  const [open, setOpen] = useState(false);
  const [page, setPage] = useState(0);
  const history = useQuery({
    queryKey: ["pharmacy", "batch-dispensing-history", batchId, page],
    queryFn: () => getBatchDispensingHistory(batchId, page, PAGE_SIZE),
    enabled: open,
  });

  return (
    <div className="w-full basis-full">
      <button
        type="button"
        aria-expanded={open}
        onClick={() => setOpen((value) => !value)}
        className="min-h-9 text-[12px] font-medium text-brand-600 hover:underline"
      >
        {open ? "Hide dispensing trace" : "View dispensing trace"} for lot {lotNumber}
      </button>
      {open && (
        <div className="mb-2 rounded-lg border border-border-subtle bg-surface-raised p-3" aria-label={`Dispensing trace for lot ${lotNumber}`}>
          {history.isLoading ? <p role="status" className="text-[12.5px] text-text-secondary">Loading dispensing trace…</p> : null}
          {history.isError ? (
            <div className="flex flex-wrap items-center gap-2 text-[12.5px]">
              <p role="alert" className="text-critical-600">{describeError(history.error)}</p>
              <button type="button" className="font-medium text-brand-600 hover:underline" onClick={() => void history.refetch()}>Retry</button>
            </div>
          ) : null}
          {history.data && history.data.items.length === 0 ? <p className="text-[12.5px] text-text-secondary">No dispensing has been recorded from this lot.</p> : null}
          {history.data && history.data.items.length > 0 ? (
            <>
              <ul className="divide-y divide-border-subtle" aria-label={`Patients who received lot ${lotNumber}`}>
                {history.data.items.map((row) => (
                  <li key={row.allocationId} className="py-2 text-[12.5px]">
                    <p className="font-medium text-text-primary">{row.patientName} <span className="font-mono text-text-secondary">· {row.patientMpi}</span></p>
                    <p className="text-text-secondary">{row.drugName}: {row.quantity} · Prescription {row.prescriptionSerial} · {new Date(row.dispensedAt).toLocaleString("en-ZA")}</p>
                    <p className="text-text-secondary">
                      Dispensed by {row.dispensedByName ?? "Unknown"}
                      {row.dispensedByRole ? ` · ${row.dispensedByRole}` : ""}
                      {row.dispensedBySapcNumber ? ` · SAPC ${row.dispensedBySapcNumber}` : ""}
                    </p>
                  </li>
                ))}
              </ul>
              <div className="mt-2 flex items-center justify-between text-[12px] text-text-secondary">
                <span>{history.data.totalItems} trace {history.data.totalItems === 1 ? "record" : "records"}</span>
                <div className="flex gap-2">
                  <button type="button" disabled={page === 0} onClick={() => setPage((current) => Math.max(0, current - 1))} className="font-medium text-brand-600 disabled:text-text-muted">Previous</button>
                  <button type="button" disabled={!history.data.hasMore} onClick={() => setPage((current) => current + 1)} className="font-medium text-brand-600 disabled:text-text-muted">Next</button>
                </div>
              </div>
            </>
          ) : null}
        </div>
      )}
    </div>
  );
}
