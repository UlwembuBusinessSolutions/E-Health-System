import { useMemo, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useParams } from "react-router-dom";
import { ArrowLeft, CheckCircle2, Megaphone, Printer, ShieldAlert, Tag, Undo2 } from "lucide-react";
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

interface Line {
  batchId: string;
  quantity: string;
  additionalAllocations: Array<{ batchId: string; quantity: string }>;
  notDispensed: boolean;
  reason: string;
  note: string;
}

const errorText = (e: unknown, fallback: string) => (e instanceof ApiError ? e.message : fallback);
const box = "rounded-xl border border-border-strong bg-surface-raised";
const lineQuantity = (line: Line) => Number(line.quantity || 0)
  + line.additionalAllocations.reduce((total, allocation) => total + Number(allocation.quantity || 0), 0);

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
  const { prescriptionId = "" } = useParams<{ prescriptionId: string }>();
  const queryClient = useQueryClient();
  const p = useQuery({ queryKey: ["prescription", prescriptionId], queryFn: () => getPrescription(prescriptionId) }).data!;
  const d = useQuery({ queryKey: prescriptionDetailsKey(prescriptionId), queryFn: () => getPrescriptionDetails(prescriptionId) }).data!;
  const h = useQuery({ queryKey: dispenseOrderKey(prescriptionId), queryFn: () => getDispenseOrder(prescriptionId) }).data!;

  const open = p.items.filter((i) => i.status !== "DISPENSED");
  const [lines, setLines] = useState<Record<string, Line>>(() =>
    Object.fromEntries(
      open.map((i) => {
        const lot = i.suggestedLot ?? i.usableLots[0];
        const qty = Math.min(i.remainingQuantity, lot?.available ?? 0);
        return [i.id, { batchId: lot?.batchId ?? "", quantity: qty > 0 ? String(qty) : "", additionalAllocations: [], notDispensed: !lot, reason: lot ? "" : "Out of stock", note: "" }];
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
      if (l && !l.notDispensed && lineQuantity(l) > 0) {
        count++;
        cost += lineQuantity(l) * price(i.id);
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
          if (l.notDispensed) return { itemId: i.id, notDispensed: true, notDispensedReason: l.reason || null, note: l.note.trim() || null };
          if (l.additionalAllocations.length > 0) {
            return {
              itemId: i.id,
              allocations: [
                { batchId: l.batchId, quantity: Number(l.quantity) },
                ...l.additionalAllocations.map((allocation) => ({ batchId: allocation.batchId, quantity: Number(allocation.quantity) })),
              ],
            };
          }
          return { itemId: i.id, batchId: l.batchId || null, quantity: Number(l.quantity) || null };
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
    } else {
      const allocations = [{ batchId: l.batchId, quantity: Number(l.quantity) }, ...l.additionalAllocations.map((allocation) => ({ batchId: allocation.batchId, quantity: Number(allocation.quantity) }))];
      const quantity = allocations.reduce((total, allocation) => total + (Number.isFinite(allocation.quantity) ? allocation.quantity : 0), 0);
      if (!(quantity > 0)) problems.push(`${i.drugName}: enter the qty issued, or tick ND.`);
      else if (quantity > i.remainingQuantity) problems.push(`${i.drugName}: at most ${i.remainingQuantity} across all batches.`);
      else if (allocations.some((allocation) => !allocation.batchId || !(allocation.quantity > 0))) problems.push(`${i.drugName}: enter a batch and quantity for each allocation.`);
      else if (new Set(allocations.map((allocation) => allocation.batchId)).size !== allocations.length) problems.push(`${i.drugName}: choose each batch only once.`);
      else if (allocations.some((allocation) => allocation.quantity > (i.usableLots.find((lot) => lot.batchId === allocation.batchId)?.available ?? 0))) problems.push(`${i.drugName}: an allocation exceeds that batch's available stock.`);
    }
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
                onChange={(c) => set(i.id, c)}
                onAddAllocation={() => {
                  const line = lines[i.id];
                  const used = new Set([line.batchId, ...line.additionalAllocations.map((allocation) => allocation.batchId)]);
                  const nextLot = i.usableLots.find((lot) => !used.has(lot.batchId));
                  if (nextLot) set(i.id, { additionalAllocations: [...line.additionalAllocations, { batchId: nextLot.batchId, quantity: "" }] });
                }}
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
  onChange,
  onAddAllocation,
  onLabel,
}: {
  n: number;
  item: PrescriptionItem;
  repeats: number;
  price: number;
  line: Line | undefined;
  reasons: string[];
  locked: boolean;
  onChange: (c: Partial<Line>) => void;
  onAddAllocation: () => void;
  onLabel: () => void;
}) {
  const dir = i.directions;
  const finished = i.status === "DISPENSED" || !line;
  const qty = line ? lineQuantity(line) : 0;
  const status = finished
    ? { text: "Dispensed", cls: "text-success-600" }
    : line.notDispensed
      ? { text: i.availableQuantity > 0 ? "Not dispensed" : "Not available", cls: "text-critical-600" }
      : { text: i.availableQuantity >= qty && qty > 0 ? "Available" : "Not available", cls: i.availableQuantity >= qty && qty > 0 ? "text-success-600" : "text-critical-600" };
  const cell = "px-2 py-2 align-top";
  const input = "w-full rounded border border-border-strong bg-surface-raised px-1.5 py-1 text-[12.5px] disabled:opacity-60";
  return (
    <tr className="border-b border-border-subtle last:border-0">
      <td className={cell}>{n}</td>
      <td className={`${cell} min-w-[150px]`}>
        <div className="font-medium text-text-primary">{i.drugName}</div>
        {i.dispensingProductName && i.dispensingProductName !== i.drugName && <div className="text-[11.5px] text-text-secondary">as {i.dispensingProductName}</div>}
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
          <div className="flex min-w-52 flex-col gap-1.5">
            <select aria-label={`Batch for ${i.drugName}`} className={input} disabled={locked || line.notDispensed} value={line.batchId} onChange={(e) => onChange({ batchId: e.target.value })}>
              {i.usableLots.map((l) => (
                <option key={l.batchId} value={l.batchId}>
                  {l.expiryDate ?? "no expiry"} - {l.lot} ({l.available} Qty)
                </option>
              ))}
            </select>
            {line.additionalAllocations.map((allocation, index) => {
              const used = new Set([line.batchId, ...line.additionalAllocations.filter((_, otherIndex) => otherIndex !== index).map((other) => other.batchId)]);
              return (
                <div key={`${allocation.batchId}-${index}`} className="grid grid-cols-[minmax(0,1fr)_4.5rem_auto] gap-1">
                  <select aria-label={`Batch allocation ${index + 2} for ${i.drugName}`} className={input} disabled={locked || line.notDispensed} value={allocation.batchId} onChange={(e) => onChange({ additionalAllocations: line.additionalAllocations.map((entry, entryIndex) => entryIndex === index ? { ...entry, batchId: e.target.value } : entry) })}>
                    {i.usableLots.filter((lot) => !used.has(lot.batchId)).map((lot) => (
                      <option key={lot.batchId} value={lot.batchId}>{lot.expiryDate ?? "no expiry"} - {lot.lot} ({lot.available} Qty)</option>
                    ))}
                    {i.usableLots.filter((lot) => lot.batchId === allocation.batchId).map((lot) => (
                      <option key={lot.batchId} value={lot.batchId}>{lot.expiryDate ?? "no expiry"} - {lot.lot} ({lot.available} Qty)</option>
                    ))}
                  </select>
                  <input aria-label={`Qty from batch ${index + 2} for ${i.drugName}`} type="number" min={1} max={i.usableLots.find((lot) => lot.batchId === allocation.batchId)?.available ?? i.remainingQuantity} className={input} disabled={locked || line.notDispensed} value={allocation.quantity} onChange={(e) => onChange({ additionalAllocations: line.additionalAllocations.map((entry, entryIndex) => entryIndex === index ? { ...entry, quantity: e.target.value } : entry) })} />
                  <button type="button" aria-label={`Remove batch allocation ${index + 2} for ${i.drugName}`} disabled={locked} className="px-1 text-critical-600 disabled:opacity-50" onClick={() => onChange({ additionalAllocations: line.additionalAllocations.filter((_, entryIndex) => entryIndex !== index) })}>Remove</button>
                </div>
              );
            })}
            {!line.notDispensed && i.usableLots.some((lot) => lot.batchId !== line.batchId && !line.additionalAllocations.some((allocation) => allocation.batchId === lot.batchId)) && (
              <button type="button" className="self-start text-[11.5px] font-medium text-brand-600 hover:underline" disabled={locked} onClick={onAddAllocation}>Add another batch</button>
            )}
          </div>
        )}
      </td>
      <td className={`${cell} max-w-[160px]`}>{dir?.instructions ?? ""}</td>
      <td className={`${cell} w-[84px]`}>
        {finished ? (
          i.dispensedQuantity
        ) : (
          <input
            aria-label={`Qty issued for ${i.drugName}`}
            type="number"
            min={1}
            max={i.remainingQuantity}
            className={input}
            disabled={locked || line.notDispensed}
            value={line.quantity}
            onChange={(e) => onChange({ quantity: e.target.value })}
          />
        )}
        {!finished && line.additionalAllocations.length > 0 && <p className="mt-1 text-[11px] text-text-secondary">Total: {qty}</p>}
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
