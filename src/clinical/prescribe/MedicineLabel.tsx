import { useEffect } from "react";
import { useParams, useSearchParams } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { Printer } from "lucide-react";
import { getPrescription } from "@/shared/api/pharmacy";
import { getPrescriptionDetails, prescriptionDetailsKey } from "@/shared/api/generatePrescription";

export interface LabelFacts {
  clinicName: string | null;
  clinicPhone?: string | null;
  patientName: string;
  medicine: string;
  directions: string;
  instructions?: string | null;
  quantity: string;
  repeats?: number;
  date: string;
  reference: string | null;
  prescriber?: string | null;
  dispensedLots?: Array<{
    batchId: string;
    lot: string;
    expiryDate: string | null;
    quantity: number;
    dispensedByName?: string | null;
    dispensedByRole?: string | null;
    dispensedBySapcNumber?: string | null;
  }>;
  dispensedByName?: string | null;
  dispensedByRole?: string | null;
  dispensedBySapcNumber?: string | null;
}

// The label stuck on the medicine (Tshwane's "Medicine Label"): who it is
// for, what it is, how to take it, how much, and where it came from.
export function MedicineLabel({ label }: { label: LabelFacts }) {
  return (
    <div
      data-theme="light"
      className="medicine-label w-full max-w-[380px] break-inside-avoid rounded-lg border-2 border-[#1c2430] bg-white p-3 font-sans text-[12.5px] leading-snug text-[#1c2430]"
    >
      <div className="flex items-baseline justify-between gap-2 border-b border-[#1c2430]/40 pb-1">
        <span className="font-semibold">{label.clinicName ?? "Clinic"}</span>
        {label.clinicPhone && <span className="text-[11px]">{label.clinicPhone}</span>}
      </div>
      <p className="mt-1.5 text-[13px] font-semibold">{label.patientName}</p>
      <p className="mt-1 font-semibold">{label.medicine}</p>
      <p className="mt-1 text-[13.5px]">{label.directions}</p>
      {label.instructions && <p className="mt-0.5">{label.instructions}</p>}
      <div className="mt-1.5 flex flex-wrap justify-between gap-x-3 text-[11.5px]">
        <span>Qty: {label.quantity}</span>
        {label.repeats ? <span>Repeats: {label.repeats}</span> : null}
        <span>{label.date}</span>
      </div>
      <div className="mt-0.5 flex flex-wrap justify-between gap-x-3 text-[11px]">
        {label.reference && <span>Ref: {label.reference}</span>}
        {label.prescriber && <span>Dr/Sr: {label.prescriber}</span>}
      {label.dispensedLots?.map((lot) => {
        const expiry = lot.expiryDate?.split("-");
        const printedExpiry = expiry?.length === 3 ? `${expiry[2]}/${expiry[1]}/${expiry[0]}` : lot.expiryDate;
        const initials = lot.dispensedByName?.split(/\s+/).filter(Boolean).map((part) => part[0]).join("").toUpperCase();
        return (
          <span key={`${lot.batchId}:${lot.dispensedByName ?? ""}:${lot.quantity}`}>
            Batch: {lot.lot}{printedExpiry ? ` · Exp: ${printedExpiry}` : ""}{lot.quantity > 0 ? ` · Qty: ${lot.quantity}` : ""}
            {initials ? ` · Dispensed by ${initials}` : ""}
            {lot.dispensedByRole ? ` · ${lot.dispensedByRole}` : ""}
            {lot.dispensedBySapcNumber ? ` · SAPC ${lot.dispensedBySapcNumber}` : ""}
          </span>
        );
      })}
        {!label.dispensedLots?.some((lot) => lot.dispensedByName) && label.dispensedByName && <span className="w-full">
          Dispensed by: {label.dispensedByName.split(/\s+/).filter(Boolean).map((part) => part[0]).join("").toUpperCase()}
          {label.dispensedByRole ? ` · ${label.dispensedByRole}` : ""}
          {label.dispensedBySapcNumber ? ` · SAPC ${label.dispensedBySapcNumber}` : ""}
        </span>}
      </div>
      <p className="mt-1 border-t border-[#1c2430]/40 pt-1 text-center text-[10.5px] font-semibold uppercase tracking-wide">
        Keep out of reach of children
      </p>
    </div>
  );
}

export function printLabels(prescriptionId: string, itemId?: string): void {
  const tab = window.open(`/print/prescription-labels/${prescriptionId}${itemId ? `?item=${itemId}` : ""}`, "labels-print", "width=520,height=760");
  if (tab) tab.opener = null;
}

// The labels of a prescription (or one item: ?item=), on their own page for the browser's print dialog.
export function PrescriptionLabelsPrintPage() {
  const { prescriptionId } = useParams<{ prescriptionId: string }>();
  const [params] = useSearchParams();
  const only = params.get("item");
  const rx = useQuery({ queryKey: ["prescription", prescriptionId], queryFn: () => getPrescription(prescriptionId as string), enabled: !!prescriptionId });
  const details = useQuery({
    queryKey: prescriptionDetailsKey(prescriptionId ?? ""),
    queryFn: () => getPrescriptionDetails(prescriptionId as string),
    enabled: !!prescriptionId,
  });
  const ready = !!rx.data && !!details.data;
  const printItems = rx.data?.items.filter((item) => (!only || item.id === only) && item.dispensedLots.length > 0) ?? [];
  useEffect(() => {
    if (!ready || printItems.length === 0) return;
    const t = setTimeout(() => window.print(), 300);
    return () => clearTimeout(t);
  }, [ready, printItems.length]);

  if (rx.isError || details.isError) return <p className="p-6 text-center text-[14px] text-critical-600">Couldn&apos;t load the labels.</p>;
  if (!ready) return <p className="p-6 text-center text-[14px] text-text-secondary">Loading the labels…</p>;
  const p = rx.data!;
  const d = details.data!;
  const date = new Date(p.createdAt).toLocaleDateString("en-GB");
  const items = printItems;
  if (items.length === 0) {
    return (
      <p role="status" className="p-6 text-center text-[14px] text-text-secondary">
        No batch is assigned yet. Dispense this medicine before printing its label.
      </p>
    );
  }
  return (
    <div className="flex min-h-screen flex-col items-center gap-4 bg-surface-sunken p-6 print:min-h-0 print:bg-white print:p-0">
      <style>{`@media print { .medicine-label { page-break-after: always; } }`}</style>
      {items.map((item) => {
        const extra = d.items.find((e) => e.itemId === item.id);
        const dispensedQuantity = item.dispensedLots.reduce((total, lot) => total + lot.quantity, 0);
        return (
          <MedicineLabel
            key={item.id}
            label={{
              clinicName: d.clinicName,
              clinicPhone: d.clinicPhone,
              patientName: p.patientName,
              medicine: item.drugName,
              directions: item.dosage,
              instructions: item.directions?.instructions ?? null,
              quantity: `${dispensedQuantity}${item.directions?.quantityUnit ? ` ${item.directions.quantityUnit}${dispensedQuantity === 1 ? "" : "s"}` : ""}`,
              repeats: extra?.repeats ?? 0,
              date,
              reference: `${p.serialNumber}${d.prescribedOnVisitNumber ? ` · ${d.prescribedOnVisitNumber}` : ""}`,
              prescriber: p.prescriberName,
              dispensedLots: item.dispensedLots,
              dispensedByName: item.dispensedByName,
              dispensedByRole: item.dispensedByRole,
              dispensedBySapcNumber: item.dispensedBySapcNumber,
            }}
          />
        );
      })}
      <button
        type="button"
        onClick={() => window.print()}
        className="fixed bottom-6 left-1/2 flex -translate-x-1/2 items-center gap-2 rounded-full bg-brand-500 px-5 py-3 text-[14px] font-semibold text-white shadow-lg print:hidden"
      >
        <Printer className="size-4" aria-hidden />
        Print again
      </button>
    </div>
  );
}
