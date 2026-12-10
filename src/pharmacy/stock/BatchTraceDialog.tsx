import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { getBatchDispensingTrace } from "@/shared/api/pharmacyStock";
import { Button } from "@/shared/components/Button";
import { Modal } from "../components/Modal";
import { ErrorState } from "../components/ErrorState";
import { SkeletonRows } from "../components/SkeletonRows";

export function BatchTraceDialog({ productName, batchId, lotNumber, expiryDate, onClose }: { productName: string; batchId: string; lotNumber: string; expiryDate: string | null; onClose: () => void }) {
  const [page, setPage] = useState(0);
  const trace = useQuery({
    queryKey: ["pharmacy", "batch-trace", batchId, page],
    queryFn: () => getBatchDispensingTrace(batchId, page),
  });
  return (
    <Modal
      open
      size="xl"
      title={"Patients who received batch " + lotNumber}
      description={productName + " · Expiry " + (expiryDate ?? "not recorded") + ". Entries identify each amount dispensed from this batch."}
      onClose={onClose}
    >
      {trace.isPending ? <SkeletonRows rows={4} /> : trace.isError ? (
        <ErrorState message="The batch trace could not be loaded." retrying={trace.isFetching} onRetry={() => void trace.refetch()} />
      ) : trace.data.items.length === 0 ? (
        <p className="rounded-lg bg-surface-sunken p-4 text-[13.5px] text-text-secondary">
          No dispensing has been recorded from this batch.
        </p>
      ) : (
        <>
          <div className="overflow-x-auto">
            <table className="w-full min-w-[760px] text-left text-[13px]">
              <thead className="border-b border-border-subtle text-[11.5px] uppercase text-text-secondary">
                <tr>{["Patient", "MPI", "Prescription", "Medicine", "Qty", "Dispensed", "By"].map((heading) => <th key={heading} className="px-2 py-2">{heading}</th>)}</tr>
              </thead>
              <tbody>
                {trace.data.items.map((row) => (
                  <tr key={row.allocationId} className="border-b border-border-subtle last:border-0">
                    <td className="px-2 py-2 font-medium">{row.patientName}</td>
                    <td className="px-2 py-2 font-mono">{row.patientMpi}</td>
                    <td className="px-2 py-2 font-mono">{row.prescriptionSerial}</td>
                    <td className="px-2 py-2">{row.drugName}</td>
                    <td className="px-2 py-2 tabular-nums">{row.quantity}</td>
                    <td className="px-2 py-2 whitespace-nowrap">{new Date(row.dispensedAt).toLocaleString("en-ZA")}</td>
                    <td className="px-2 py-2">{row.dispensedByName ?? "—"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="mt-3 flex items-center justify-between gap-3 text-[12.5px] text-text-secondary">
            <span>{trace.data.totalItems} dispensing record{trace.data.totalItems === 1 ? "" : "s"}</span>
            <div className="flex gap-2">
              <Button variant="secondary" disabled={page === 0} onClick={() => setPage((current) => Math.max(0, current - 1))}>Previous</Button>
              <Button variant="secondary" disabled={!trace.data.hasMore} onClick={() => setPage((current) => current + 1)}>Next</Button>
            </div>
          </div>
        </>
      )}
    </Modal>
  );
}
