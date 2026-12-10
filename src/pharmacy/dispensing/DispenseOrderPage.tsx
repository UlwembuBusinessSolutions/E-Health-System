import { useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useParams } from "react-router-dom";
import { useAuth } from "@/auth/AuthContext";
import { ArrowLeft, CheckCircle2, Megaphone, Plus, Printer, ShieldAlert, Tag, Trash2, Undo2 } from "lucide-react";
import { Card } from "@/shared/components/Card";
import { Button } from "@/shared/components/Button";
import { SignaturePad } from "@/shared/components/SignaturePad";
import { ApiError } from "@/shared/api/client";
import { getPrescription, WITNESS_REQUIRED_MESSAGE, type PrescriptionItem, type WitnessCredentials } from "@/shared/api/pharmacy";
import { getPrescriptionDetails, hhmm, prescriptionDetailsKey, rands } from "@/shared/api/generatePrescription";
import {
  callPrescriptionPatient,
  dispenseOrderKey,
  getDispenseOrder,
  returnPrescriptionToClinic,
  submitDispenseOrder,
  type OrderOutcome,
} from "@/shared/api/dispenseOrder";
import { printLabels } from "@/clinical/prescribe/MedicineLabel";
import { printPrescription } from "@/shared/lib/printPrescription";
import { blobToDataUrl } from "../lib/blobToDataUrl";
import { WitnessDialog } from "./WitnessDialog";
import { PrescriptionCard } from "./PrescriptionCard";

interface BatchAllocationDraft {
  batchId: string;
  quantity: string;
}

interface Line {
  allocations: BatchAllocationDraft[];
  notDispensed: boolean;
  reason: string;
  note: string;
}

function suggestedAllocations(item: PrescriptionItem): BatchAllocationDraft[] {
  let remaining = Math.min(item.remainingQuantity, item.availableQuantity);
  const allocations: BatchAllocationDraft[] = [];
  for (const lot of item.usableLots) {
    if (remaining <= 0) break;
    const quantity = Math.min(remaining, lot.available);
    if (quantity > 0) allocations.push({ batchId: lot.batchId, quantity: String(quantity) });
    remaining -= quantity;
  }
  return allocations;
}

function allocatedQuantity(line: Line | undefined): number {
  return (line?.allocations ?? []).reduce((sum, allocation) => sum + (Number(allocation.quantity) || 0), 0);
}

const errorText = (e: unknown, fallback: string) => (e instanceof ApiError ? e.message : fallback);
const box = "rounded-xl border border-border-strong bg-surface-raised";

// Tshwane's Dispensing/order page: the prescription as a grid, each line
// issued from the batch the pharmacist picks (expiry · batch · qty on the
// shelf), the qty issued, ND (not dispensed, with a reason) and its status
// and label; then notes, the patient's signature and Dispense, which closes
// the patient's pharmacy ticket. Return Prescription sends the patient back
// to the clinic. Out of stock is simply "Not available": nothing to buy.
export function DispenseOrderPage() {
  const { prescriptionId = "" } = useParams<{ prescriptionId: string }>();
  const rx = useQuery({ queryKey: ["prescription", prescriptionId], queryFn: () => getPrescription(prescriptionId) });
  const details = useQuery({ queryKey: prescriptionDetailsKey(prescriptionId), queryFn: () => getPrescriptionDetails(prescriptionId) });
  const header = useQuery({ queryKey: dispenseOrderKey(prescriptionId), queryFn: () => getDispenseOrder(prescriptionId) });
  if (rx.isLoading || details.isLoading || header.isLoading) return <Card className="p-6 text-[14px] text-text-secondary">Loading the prescription…</Card>;
  if (!rx.data || !details.data || !header.data)
    return <Card className="p-6 text-[14px] text-critical-600">{errorText(rx.error ?? details.error ?? header.error, "The prescription couldn't be loaded.")}</Card>;
  return <Order key={prescriptionId} />;
}

function Order() {
  const { user } = useAuth();
  const { prescriptionId = "" } = useParams<{ prescriptionId: string }>();
  const queryClient = useQueryClient();
  const p = useQuery({ queryKey: ["prescription", prescriptionId], queryFn: () => getPrescription(prescriptionId) }).data!;
  const d = useQuery({ queryKey: prescriptionDetailsKey(prescriptionId), queryFn: () => getPrescriptionDetails(prescriptionId) }).data!;
  const h = useQuery({ queryKey: dispenseOrderKey(prescriptionId), queryFn: () => getDispenseOrder(prescriptionId) }).data!;

  const open = p.items.filter((i) => i.status !== "DISPENSED");
  const [lines, setLines] = useState<Record<string, Line>>(() =>
    Object.fromEntries(
      open.map((i) => {
        const allocations = suggestedAllocations(i);
        const hasStock = allocations.length > 0;
        return [i.id, { allocations, notDispensed: !hasStock, reason: hasStock ? "" : "Out of stock", note: "" }];
      }),
    ),
  );
  const [notes, setNotes] = useState("");
  const [signature, setSignature] = useState<Blob | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [witnessOpen, setWitnessOpen] = useState(false);
  const [returning, setReturning] = useState(false);
  const [returnNote, setReturnNote] = useState("");
  const [more, setMore] = useState(false);
  const [done, setDone] = useState<OrderOutcome | null>(null);
  const [returned, setReturned] = useState<{ clinicName: string | null; newTicket: string | null } | null>(null);
  const [called, setCalled] = useState<string | null>(null);

  const set = (id: string, change: Partial<Line>) => setLines((all) => ({ ...all, [id]: { ...all[id], ...change } }));
  const setAllocation = (id: string, index: number, change: Partial<BatchAllocationDraft>) =>
    setLines((all) => ({
      ...all,
      [id]: {
        ...all[id],
        allocations: all[id].allocations.map((allocation, current) => {
          if (current !== index) return allocation;
          if (change.batchId === undefined) return { ...allocation, ...change };
          const nextLot = p.items.find((item) => item.id === id)?.usableLots.find((lot) => lot.batchId === change.batchId);
          const quantity = Number(allocation.quantity) || 0;
          return { ...allocation, ...change, quantity: String(Math.min(quantity, nextLot?.available ?? 0)) };
        }),
      },
    }));
  const addAllocation = (id: string) => {
    const item = p.items.find((candidate) => candidate.id === id);
    if (!item) return;
    setLines((all) => {
      const line = all[id];
      const used = new Set(line.allocations.map((allocation) => allocation.batchId));
      const nextLot = item.usableLots.find((lot) => !used.has(lot.batchId));
      return nextLot ? { ...all, [id]: { ...line, allocations: [...line.allocations, { batchId: nextLot.batchId, quantity: "" }] } } : all;
    });
  };
  const removeAllocation = (id: string, index: number) =>
    setLines((all) => ({
      ...all,
      [id]: { ...all[id], allocations: all[id].allocations.filter((_, current) => current !== index) },
    }));
  const price = (itemId: string) => d.items.find((x) => x.itemId === itemId)?.unitPrice ?? 0;
  const refresh = () => {
    for (const key of [["prescription", prescriptionId], prescriptionDetailsKey(prescriptionId), dispenseOrderKey(prescriptionId), ["dispensing-list"]])
      void queryClient.invalidateQueries({ queryKey: key });
  };

  const available = open.filter((i) => i.availableQuantity > 0).length;
  const totals = useMemo(() => {
    let cost = 0;
    let count = 0;
    // What has been handed over already counts too.
    for (const i of p.items) {
      if (i.dispensedQuantity > 0 && !lines[i.id]) {
        count++;
        cost += i.dispensedQuantity * price(i.id);
      }
    }
    for (const i of open) {
      const l = lines[i.id];
      if (l && !l.notDispensed && allocatedQuantity(l) > 0) {
        count++;
        cost += allocatedQuantity(l) * price(i.id);
      }
    }
    return { cost, count };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [lines]);

  const dispense = useMutation({
    mutationFn: async (witness?: WitnessCredentials) =>
      submitDispenseOrder(prescriptionId, {
        lines: open.map((i) => {
          const l = lines[i.id];
          return l.notDispensed
            ? { itemId: i.id, notDispensed: true, notDispensedReason: l.reason || null, note: l.note.trim() || null }
            : {
                itemId: i.id,
                allocations: l.allocations.map((allocation) => ({
                  batchId: allocation.batchId,
                  quantity: Number(allocation.quantity) || 0,
                })),
              };
        }),
        notes: notes.trim() || null,
        signature: signature ? await blobToDataUrl(signature) : null,
        witness: witness ?? null,
      }),
    onSuccess: (r) => {
      setDone(r);
      setWitnessOpen(false);
      setError(null);
      refresh();
      window.scrollTo({ top: 0, behavior: "smooth" });
    },
    onError: (e) => {
      if (e instanceof ApiError && e.message === WITNESS_REQUIRED_MESSAGE) setWitnessOpen(true);
      else setError(errorText(e, "Nothing was dispensed. Check the connection and try again."));
    },
  });
  const sendBack = useMutation({
    mutationFn: () => returnPrescriptionToClinic(prescriptionId, returnNote.trim()),
    onSuccess: (r) => {
      setReturned(r);
      refresh();
    },
    onError: (e) => setError(errorText(e, "The prescription wasn't returned.")),
  });
  const call = useMutation({
    mutationFn: () => callPrescriptionPatient(prescriptionId),
    onMutate: () => setCalled(null),
    onSuccess: (r) => {
      setCalled(`Ticket ${r.ticket} called to the pharmacy counter.`);
      void queryClient.invalidateQueries({ queryKey: dispenseOrderKey(prescriptionId) });
      void queryClient.invalidateQueries({ queryKey: ["dispensing-list"] });
      void queryClient.invalidateQueries({ queryKey: ["queue"] });
    },
    onError: (e) => setCalled(errorText(e, "The patient couldn't be called.")),
  });

  const problems: string[] = [];
  for (const i of open) {
    const l = lines[i.id];
    if (l.notDispensed) {
      if (!l.reason) problems.push(`${i.drugName}: choose why it is not dispensed.`);
      else if (l.reason === "Other" && !l.note.trim()) problems.push(`${i.drugName}: say why it is not dispensed.`);
    } else if (l.allocations.length === 0) problems.push(`${i.drugName}: add at least one batch allocation, or tick ND.`);
    else if (allocatedQuantity(l) > i.remainingQuantity) problems.push(`${i.drugName}: at most ${i.remainingQuantity} across all batches.`);
    else if (l.allocations.some((allocation) => {
      const lot = i.usableLots.find((candidate) => candidate.batchId === allocation.batchId);
      const quantity = Number(allocation.quantity);
      return !lot || !(quantity > 0) || quantity > lot.available;
    })) problems.push(`${i.drugName}: each batch quantity must be between 1 and that batch's available stock.`);
    else if (new Set(l.allocations.map((allocation) => allocation.batchId)).size !== l.allocations.length)
      problems.push(`${i.drugName}: choose each batch only once.`);
  }
  const locked = !!h.returned || !!returned || open.length === 0;
  const v = d.vitals;
  const allergies = d.allergiesNow;

  return (
    <div className="mx-auto flex w-full max-w-7xl flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Link to={`/app/pharmacy/dispensing`} className="inline-flex items-center gap-1.5 text-[13.5px] text-text-secondary hover:text-text-primary">
          <ArrowLeft className="size-4" aria-hidden /> Dispensing list
        </Link>
        <div className="flex flex-wrap gap-2">
          {h.ticket && !locked && !done && ["ISSUED", "CALLED", "MISSED"].includes(h.ticketStatus ?? "") && (
            <Button variant="secondary" loading={call.isPending} onClick={() => call.mutate()}>
              <Megaphone className="size-4" aria-hidden /> {h.ticketStatus === "CALLED" ? "Recall" : "Call name"}
            </Button>
          )}
          <Button variant="secondary" onClick={() => printPrescription(prescriptionId)}>
            <Printer className="size-4" aria-hidden /> Print prescription
          </Button>
          <Button variant="secondary" onClick={() => printLabels(prescriptionId)}>
            <Tag className="size-4" aria-hidden /> Print labels
          </Button>
        </div>
      </div>
      {called && <p role="status" className="text-[13px] text-text-primary">{called}</p>}
      <p className={`${box} px-4 py-2 text-[13px] text-text-secondary`} aria-label="Signed-in dispensing staff">
        Signed in as <strong className="text-text-primary">{user?.firstName} {user?.lastName}</strong>
        {user?.role && <> · {user.role}</>}{user?.sapcNumber && <> · SAPC {user.sapcNumber}</>}
      </p>

      {/* Header, as Tshwane prints it */}
      <section className={`${box} grid gap-x-6 gap-y-2 p-4 text-[13px] md:grid-cols-3`} aria-label="Prescription">
        <div>
          <p className="text-[16px] font-semibold text-text-primary">{p.patientName}</p>
          <p className="font-mono text-text-secondary">{p.patientMpi}</p>
          <p className="mt-1">
            <span className="text-text-secondary">Prescription </span>
            <span className="font-mono font-semibold">{p.serialNumber}</span>
            <span className="text-text-secondary"> · {new Date(p.createdAt).toLocaleString("en-ZA")}</span>
          </p>
          {h.ticket && (
            <p>
              <span className="text-text-secondary">Ticket </span>
              <span className="font-mono font-semibold">{h.ticket}</span> <span className="text-text-secondary">({h.ticketStatus?.toLowerCase()})</span>
            </p>
          )}
        </div>
        <div>
          <p>
            <span className="text-text-secondary">Clinic: </span>
            {d.clinicName ?? "—"} {d.prescribedOnVisitNumber && <span className="font-mono text-text-secondary">· {d.prescribedOnVisitNumber}</span>}
          </p>
          <p>
            <span className="text-text-secondary">Prescriber: </span>
            {p.prescriberName ?? "—"}
            {p.prescriberRegistrationNumber && <span className="font-mono text-text-secondary"> · {p.prescriberRegistrationNumber}</span>}
          </p>
          <p>
            <span className="text-text-secondary">Dispenser: </span>
            {h.dispenserName ?? "—"}
            {h.dispenserRegistration && <span className="font-mono text-text-secondary"> · SAPC {h.dispenserRegistration}</span>}
          </p>
          <p>
            <span className="text-text-secondary">Stock point: </span>
            {h.pharmacyName}
            {open.length > 0 && <span className="text-text-secondary"> ({available}/{open.length} items available)</span>}
          </p>
        </div>
        <div>
          <p className="flex flex-wrap items-center gap-1">
            <span className="text-text-secondary">Allergies:</span>
            {allergies.status === "KNOWN" ? (
              <span className="inline-flex items-center gap-1 rounded bg-critical-50 px-1.5 font-semibold text-critical-600">
                <ShieldAlert className="size-3.5" aria-hidden /> {allergies.allergies.map((a) => a.name).join(", ")}
              </span>
            ) : (
              <span className={allergies.status === "NONE_KNOWN" ? "text-success-600" : "font-semibold text-critical-600"}>
                {allergies.status === "NONE_KNOWN" ? "None known" : "Unknown"}
              </span>
            )}
          </p>
          {v && (
            <p className="mt-1 flex flex-wrap gap-1.5">
              {[
                ["BP", v.bloodPressure],
                ["Glucose", v.glucose != null ? `${v.glucose} mmol/L` : null],
                ["Weight", v.weightKg != null ? `${v.weightKg} kg` : null],
                ["Temp", v.temperature != null ? `${v.temperature} °C` : null],
              ]
                .filter(([, x]) => x)
                .map(([k, x]) => (
                  <span key={k} className="rounded border border-border-subtle px-1.5 py-0.5 text-[12px]">
                    <span className="text-text-secondary">{k} </span>
                    {x}
                  </span>
                ))}
            </p>
          )}
          <p className="mt-1">
            <span className="text-text-secondary">Diagnosis: </span>
            {d.diagnoses.map((x) => [x.code, x.name].filter(Boolean).join(" ")).join("; ") || "—"}
          </p>
        </div>
        <div className="border-t border-border-subtle pt-2 md:col-span-3">
          <span className="font-semibold">Follow Up Visit Date: </span>
          {h.followUp && h.followUp.status !== "CANCELLED"
            ? `${h.followUp.date} at ${hhmm(h.followUp.time)} · ${h.followUp.reason ?? "Follow-up"} · ${h.followUp.clinicName ?? ""}`
            : "None booked"}
        </div>
      </section>

      {(h.returned || returned) && (
        <Card className="border-critical-500/40 bg-critical-50 p-4 text-[13.5px] text-critical-600">
          Returned to the clinic{h.returned ? ` by ${h.returned.byName ?? "the pharmacy"} on ${new Date(h.returned.at).toLocaleString("en-ZA")}: ${h.returned.note}` : ""}
          {returned && ` — the patient goes back to ${returned.clinicName ?? "the clinic"}${returned.newTicket ? ` with ticket ${returned.newTicket}` : ""}.`}
        </Card>
      )}

      {done && (
        <Card className="p-5">
          <div className="flex items-start gap-3">
            <CheckCircle2 className="mt-0.5 size-6 shrink-0 text-success-600" aria-hidden />
            <div className="text-[13.5px]">
              <p className="text-[16px] font-semibold text-text-primary">Dispensed {p.serialNumber}</p>
              <ul className="mt-1 list-disc pl-5">
                {done.issued.map((x) => (
                  <li key={x.itemId}>
                    {x.drugName}: {x.quantity} issued ({x.lots.map((l) => `batch ${l.lot.lotNumber}${l.lot.expiryDate ? `, exp ${l.lot.expiryDate}` : ""}`).join("; ")})
                    {x.stillOwed > 0 && <strong> · {x.stillOwed} still owed</strong>}
                  </li>
                ))}
                {done.notDispensed.map((x) => (
                  <li key={x.itemId} className="text-text-secondary">
                    {x.drugName}: not dispensed — {x.reason}
                  </li>
                ))}
              </ul>
              <p className="mt-2 text-text-secondary">
                {done.ticketClosed ? `Ticket ${done.ticket} closed.` : "No open pharmacy ticket to close."}
                {h.followUp && h.followUp.status !== "CANCELLED" && ` Remind the patient: follow-up on ${h.followUp.date} at ${hhmm(h.followUp.time)}.`}
              </p>
            </div>
          </div>
          <div className="mt-4 flex flex-wrap gap-2">
            <Button onClick={() => printLabels(prescriptionId)}>
              <Tag className="size-4" aria-hidden /> Print labels
            </Button>
            <Link to="/app/pharmacy/dispensing" className="inline-flex">
              <Button variant="secondary">Next patient</Button>
            </Link>
          </div>
        </Card>
      )}

      {/* The grid */}
      <section className={`${box} overflow-x-auto`} aria-label="Medicines">
        <table className="w-full min-w-[1040px] text-left text-[12.5px]">
          <thead className="border-b border-border-strong bg-surface-sunken/60 text-[11.5px] uppercase tracking-wide text-text-secondary">
            <tr>
              {["#", "Product", "Dosage", "Form", "Int.", "Dur.", "Rep.", "Calc.", "Exp date / batch no.", "Inst.", "Qty issued", "ND", "Status", "Cost", ""].map((x, i) => (
                <th key={i} className="px-2 py-2 font-semibold">
                  {x}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {p.items.map((i, n) => (
              <ItemLine
                key={i.id}
                n={n + 1}
                item={i}
                repeats={d.items.find((x) => x.itemId === i.id)?.repeats ?? 0}
                price={price(i.id)}
                line={lines[i.id]}
                reasons={h.notDispensedReasons}
                locked={locked || !!done}
                onAddAllocation={() => addAllocation(i.id)}
                onAllocationChange={(index, change) => setAllocation(i.id, index, change)}
                onRemoveAllocation={(index) => removeAllocation(i.id, index)}
                onChange={(c) => set(i.id, c)}
                onLabel={() => printLabels(prescriptionId, i.id)}
              />
            ))}
          </tbody>
        </table>
        <div className="flex flex-wrap justify-end gap-6 border-t border-border-strong px-4 py-2 text-[13.5px]">
          <span>
            Items: <strong>{totals.count}</strong> of {p.items.length}
          </span>
          <span>
            Total: <strong>{rands(totals.cost)}</strong>
          </span>
        </div>
      </section>

      {d.notes && (
        <p className="text-[13px]">
          <span className="font-semibold">Prescriber&apos;s notes: </span>
          {d.notes}
        </p>
      )}

      {!locked && !done && (
        <section className={`${box} grid gap-4 p-4 md:grid-cols-2`} aria-label="Dispense">
          <div>
            <label htmlFor="disp-notes" className="text-[13.5px] font-semibold text-text-primary">
              Notes
            </label>
            <textarea
              id="disp-notes"
              rows={4}
              maxLength={500}
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              placeholder="Counselling given, anything to remember (optional)"
              className="mt-1 w-full rounded-lg border border-border-strong bg-surface-raised px-3 py-2 text-[13.5px] outline-none focus:border-brand-400"
            />
          </div>
          <div>
            <p className="text-[13.5px] font-semibold text-text-primary">Patient&apos;s signature (optional)</p>
            <SignaturePad onChange={setSignature} prompt="The patient signs for the medicine" />
          </div>
          {error && (
            <p role="alert" className="rounded-lg border border-critical-500/40 bg-critical-50 px-3 py-2 text-[13px] text-critical-600 md:col-span-2">
              {error}
            </p>
          )}
          {problems.length > 0 && (
            <ul className="list-disc pl-5 text-[12.5px] text-text-secondary md:col-span-2">
              {problems.slice(0, 4).map((x) => (
                <li key={x}>{x}</li>
              ))}
            </ul>
          )}
          <div className="flex flex-wrap gap-2 md:col-span-2">
            <Button loading={dispense.isPending} disabled={problems.length > 0} onClick={() => dispense.mutate(undefined)}>
              Dispense
            </Button>
            {p.items.every((i) => i.dispensedQuantity === 0) && (
              <Button variant="danger" onClick={() => setReturning((x) => !x)}>
                <Undo2 className="size-4" aria-hidden /> Return prescription
              </Button>
            )}
            <Button variant="ghost" onClick={() => setMore((x) => !x)}>
              {more ? "Hide" : "More"}: substitute, someone else collects, message prescriber
            </Button>
          </div>
          {returning && (
            <div className="rounded-lg border border-critical-500/40 p-3 md:col-span-2">
              <label htmlFor="return-note" className="text-[13px] font-semibold">
                Send the patient back to the clinic? Say why (the clinic sees this).
              </label>
              <textarea
                id="return-note"
                rows={2}
                maxLength={1000}
                value={returnNote}
                onChange={(e) => setReturnNote(e.target.value)}
                className="mt-1 w-full rounded-lg border border-border-strong bg-surface-raised px-3 py-2 text-[13.5px]"
              />
              <div className="mt-2 flex gap-2">
                <Button variant="danger" disabled={!returnNote.trim()} loading={sendBack.isPending} onClick={() => sendBack.mutate()}>
                  Return to clinic
                </Button>
                <Button variant="ghost" onClick={() => setReturning(false)}>
                  Cancel
                </Button>
              </div>
            </div>
          )}
        </section>
      )}
      {more && !locked && <PrescriptionCard prescription={p} />}

      {witnessOpen && (
        <WitnessDialog
          facilityId={p.facilityId}
          pending={dispense.isPending}
          errorMessage={dispense.error instanceof ApiError && dispense.error.message !== WITNESS_REQUIRED_MESSAGE ? dispense.error.message : null}
          onConfirm={(w) => dispense.mutate(w)}
          onCancel={() => setWitnessOpen(false)}
        />
      )}
    </div>
  );
}

function ItemLine({
  n,
  item: i,
  repeats,
  price,
  line,
  reasons,
  locked,
  onAddAllocation,
  onAllocationChange,
  onRemoveAllocation,
  onChange,
  onLabel,
}: {
  n: number;
  item: PrescriptionItem;
  repeats: number;
  price: number;
  line: Line | undefined;
  reasons: string[];
  locked: boolean;
  onAddAllocation: () => void;
  onAllocationChange: (index: number, change: Partial<BatchAllocationDraft>) => void;
  onRemoveAllocation: (index: number) => void;
  onChange: (c: Partial<Line>) => void;
  onLabel: () => void;
}) {
  const dir = i.directions;
  const finished = i.status === "DISPENSED" || !line;
  const qty = allocatedQuantity(line);
  const selectedBatches = new Set(line?.allocations.map((allocation) => allocation.batchId) ?? []);
  const canAddAllocation = i.usableLots.some((lot) => !selectedBatches.has(lot.batchId));
  const allocationInvalid = !!line && line.allocations.some((allocation) => {
    const lot = i.usableLots.find((candidate) => candidate.batchId === allocation.batchId);
    const quantity = Number(allocation.quantity);
    return !lot || !(quantity > 0) || quantity > lot.available;
  });
  const status = finished
    ? { text: "Dispensed", cls: "text-success-600" }
    : line.notDispensed
      ? { text: i.availableQuantity > 0 ? "Not dispensed" : "Not available", cls: "text-critical-600" }
      : { text: qty > 0 && qty <= i.remainingQuantity && !allocationInvalid ? "Available" : "Check allocations", cls: qty > 0 && qty <= i.remainingQuantity && !allocationInvalid ? "text-success-600" : "text-critical-600" };
  const cell = "px-2 py-2 align-top";
  const input = "w-full rounded border border-border-strong bg-surface-raised px-1.5 py-1 text-[12.5px] disabled:opacity-60";
  return (
    <tr className="border-b border-border-subtle last:border-0">
      <td className={cell}>{n}</td>
      <td className={`${cell} min-w-[150px]`}>
        <div className="font-medium text-text-primary">{i.drugName}</div>
        {i.dispensingProductName && i.dispensingProductName !== i.drugName && <div className="text-[11.5px] text-text-secondary">as {i.dispensingProductName}</div>}
        {i.dispensedLots.some((lot) => lot.dispensedByName) ? (
          <div className="mt-0.5 text-[11.5px] text-text-secondary">
            {i.dispensedLots.filter((lot) => lot.dispensedByName).map((lot) => (
              <div key={`${lot.batchId}:${lot.dispensedByName}:${lot.quantity}`}>
                Previously issued {lot.quantity} from batch {lot.lot} by {lot.dispensedByName}
                {lot.dispensedByRole ? ` · ${lot.dispensedByRole}` : ""}
                {lot.dispensedBySapcNumber ? ` · SAPC ${lot.dispensedBySapcNumber}` : ""}
              </div>
            ))}
          </div>
        ) : i.dispensedByName ? (
          <div className="mt-0.5 text-[11.5px] text-text-secondary">
            Dispensed by {i.dispensedByName}{i.dispensedByRole ? ` · ${i.dispensedByRole}` : ""}{i.dispensedBySapcNumber ? ` · SAPC ${i.dispensedBySapcNumber}` : ""}
          </div>
        ) : null}
      </td>
      <td className={cell}>{dir?.dose ?? i.dosage}</td>
      <td className={cell}>{dir?.route ?? "—"}</td>
      <td className={cell}>{dir?.frequency ?? "—"}</td>
      <td className={cell}>{dir?.duration ?? "—"}</td>
      <td className={cell}>{repeats}</td>
      <td className={cell}>
        {i.quantity} {dir?.quantityUnit ?? ""}
        {i.dispensedQuantity > 0 && !finished && <div className="text-[11.5px] text-text-secondary">{i.remainingQuantity} left</div>}
      </td>
      <td className={`${cell} min-w-[170px]`}>
        {finished ? (
          "—"
        ) : i.usableLots.length === 0 ? (
          <span className="text-critical-600">No stock</span>
        ) : (
          <div className="flex min-w-[190px] flex-col gap-2">
            {line.allocations.map((allocation, index) => (
              <div key={`${allocation.batchId}-${index}`} className="flex items-center gap-1.5">
                <select
                  aria-label={`Batch ${index + 1} for ${i.drugName}`}
                  className={input}
                  disabled={locked || line.notDispensed}
                  value={allocation.batchId}
                  onChange={(e) => onAllocationChange(index, { batchId: e.target.value })}
                >
                  {i.usableLots.filter((lot) => lot.batchId === allocation.batchId || !selectedBatches.has(lot.batchId)).map((lot) => (
                    <option key={lot.batchId} value={lot.batchId}>
                      {lot.expiryDate ?? "no expiry"} - {lot.lot} ({lot.available} Qty)
                    </option>
                  ))}
                </select>
                {line.allocations.length > 1 && (
                  <button type="button" aria-label={`Remove batch ${index + 1} for ${i.drugName}`} title="Remove batch"
                    className="grid size-8 shrink-0 place-items-center rounded text-text-secondary hover:bg-surface-sunken"
                    disabled={locked || line.notDispensed} onClick={() => onRemoveAllocation(index)}>
                    <Trash2 className="size-3.5" aria-hidden />
                  </button>
                )}
              </div>
            ))}
            {canAddAllocation && (
              <button type="button" className="inline-flex min-h-8 items-center gap-1 self-start rounded px-1.5 text-[11.5px] font-medium text-brand-600 hover:bg-brand-50 disabled:opacity-50"
                disabled={locked || line.notDispensed} onClick={onAddAllocation}>
                <Plus className="size-3.5" aria-hidden /> Add batch
              </button>
            )}
          </div>
        )}
      </td>
      <td className={`${cell} max-w-[160px]`}>{dir?.instructions ?? ""}</td>
      <td className={`${cell} w-[110px]`}>
        {finished ? (
          i.dispensedQuantity
        ) : (
          <div className="flex flex-col gap-2">
            {line.allocations.map((allocation, index) => {
              const lot = i.usableLots.find((candidate) => candidate.batchId === allocation.batchId);
              return (
                <input key={`${allocation.batchId}-${index}`} aria-label={`Qty from batch ${index + 1} for ${i.drugName}`}
                  type="number" min={1} max={lot?.available ?? 0} className={input}
                  disabled={locked || line.notDispensed} value={allocation.quantity}
                  onChange={(e) => onAllocationChange(index, { quantity: e.target.value })} />
              );
            })}
            {line.allocations.length > 1 && <p className="text-[11px] text-text-secondary">Total: {qty}</p>}
          </div>
        )}
      </td>
      <td className={`${cell} min-w-[150px]`}>
        {!finished && (
          <>
            <input
              type="checkbox"
              aria-label={`Not dispensed: ${i.drugName}`}
              className="size-4 accent-brand-500"
              disabled={locked}
              checked={line.notDispensed}
              onChange={(e) => onChange({ notDispensed: e.target.checked, reason: e.target.checked ? line.reason || (i.availableQuantity > 0 ? "" : "Out of stock") : "" })}
            />
            {line.notDispensed && (
              <>
                <select aria-label={`Why ${i.drugName} is not dispensed`} className={`${input} mt-1`} disabled={locked} value={line.reason} onChange={(e) => onChange({ reason: e.target.value })}>
                  <option value="">Reason…</option>
                  {reasons.map((r) => (
                    <option key={r}>{r}</option>
                  ))}
                </select>
                {line.reason === "Other" && (
                  <input aria-label="Other reason" className={`${input} mt-1`} disabled={locked} value={line.note} onChange={(e) => onChange({ note: e.target.value })} placeholder="Why" />
                )}
              </>
            )}
          </>
        )}
      </td>
      <td className={`${cell} font-semibold ${status.cls}`}>{status.text}</td>
      <td className={`${cell} whitespace-nowrap`}>
        {price > 0 ? (
          <>
            {rands(price)} × {finished ? i.dispensedQuantity : line.notDispensed ? 0 : qty}
            <div className="font-semibold">{rands(price * (finished ? i.dispensedQuantity : line.notDispensed ? 0 : qty))}</div>
          </>
        ) : (
          "—"
        )}
      </td>
      <td className={cell}>
        <button type="button" aria-label={`Print label for ${i.drugName}`} onClick={onLabel} className="rounded p-1 text-text-secondary hover:bg-surface-sunken">
          <Tag className="size-4" aria-hidden />
        </button>
      </td>
    </tr>
  );
}
