import type { BatchPayload, ReceiveForm, ReceiveFormLine, ReceivePayload, RejectReason } from "@/shared/api/pharmacyReceivingOrders";

// The receive screen's state and rules: a line arrives in one or more batches;
// each batch has a batch number, expiry and the packs delivered, and may have
// packs rejected (with a reason), an invoice price and cold-chain readings.
// The same checks the server makes, so mistakes show before posting.

export const MAX_PACKS = 99_999;

export const REJECT_LABEL: Record<RejectReason, string> = {
  DAMAGED: "Damaged",
  SHORT: "Short (missing from the delivery)",
  WRONG_ITEM: "Wrong item",
  NEAR_EXPIRY: "Expires too soon",
};

export const REJECT_REASONS: RejectReason[] = ["DAMAGED", "SHORT", "WRONG_ITEM", "NEAR_EXPIRY"];

export interface BatchDraft {
  key: string;
  lotNumber: string;
  expiryDate: string;
  packs: string;
  /** Rejected packs, a reason and a note are shown once the receiver says there is a problem. */
  problem: boolean;
  rejectedPacks: string;
  rejectReason: RejectReason | "";
  rejectNote: string;
  invoicePackCost: string;
  temperatureC: string;
  coldBoxIntact: boolean;
  serialNumbers: string;
}

/** Batches per order line. A line with none is not in this delivery. */
export type Drafts = Record<string, BatchDraft[]>;

let nextKey = 0;
export function blankBatch(packs?: number): BatchDraft {
  nextKey += 1;
  return {
    key: `b${nextKey}`,
    lotNumber: "",
    expiryDate: "",
    packs: packs && packs > 0 ? String(packs) : "",
    problem: false,
    rejectedPacks: "",
    rejectReason: "",
    rejectNote: "",
    invoicePackCost: "",
    temperatureC: "",
    coldBoxIntact: true,
    serialNumbers: "",
  };
}

const wholeNumber = (raw: string): number | null => (/^\d+$/.test(raw.trim()) ? Number(raw.trim()) : null);

export function packsOf(batch: BatchDraft): number {
  return wholeNumber(batch.packs) ?? 0;
}

export function rejectedOf(batch: BatchDraft): number {
  return batch.problem ? wholeNumber(batch.rejectedPacks) ?? 0 : 0;
}

export function keptOf(batch: BatchDraft): number {
  return Math.max(packsOf(batch) - rejectedOf(batch), 0);
}

export function serialsOf(batch: BatchDraft): string[] {
  return batch.serialNumbers.split(/[\n,]/).map((s) => s.trim()).filter(Boolean);
}

export interface LineTally {
  delivered: number;
  kept: number;
  rejected: number;
}

export function tally(batches: BatchDraft[]): LineTally {
  return batches.reduce((t, b) => ({ delivered: t.delivered + packsOf(b), kept: t.kept + keptOf(b), rejected: t.rejected + rejectedOf(b) }),
    { delivered: 0, kept: 0, rejected: 0 });
}

export interface Totals {
  lines: number;
  kept: number;
  rejected: number;
  value: number;
}

export function totals(form: ReceiveForm, drafts: Drafts): Totals {
  return form.lines.reduce((t, line) => {
    const batches = drafts[line.lineId] ?? [];
    if (batches.length === 0) return t;
    const lineTally = tally(batches);
    return {
      lines: t.lines + 1,
      kept: t.kept + lineTally.kept,
      rejected: t.rejected + lineTally.rejected,
      value: Math.round((t.value + lineTally.kept * line.packCost) * 100) / 100,
    };
  }, { lines: 0, kept: 0, rejected: 0, value: 0 });
}

export interface Problems {
  /** Shown at the top of the form. */
  messages: string[];
  /** Keyed by batch key. */
  batches: Record<string, string[]>;
  /** Keyed by order line id. */
  lines: Record<string, string>;
}

export const NO_PROBLEMS: Problems = { messages: [], batches: {}, lines: {} };

function batchProblems(line: ReceiveFormLine, batch: BatchDraft, today: string): string[] {
  const problems: string[] = [];
  const packs = wholeNumber(batch.packs);
  if (packs === null || packs < 1 || packs > MAX_PACKS) problems.push(`Packs delivered: a whole number from 1 to ${MAX_PACKS.toLocaleString("en-US")}.`);
  if (line.expiryTracked && !batch.lotNumber.trim()) problems.push("Enter the batch number.");
  if (batch.lotNumber.trim().length > 100) problems.push("The batch number can be at most 100 characters.");
  if (line.expiryTracked && !batch.expiryDate) problems.push("Enter the expiry date.");
  else if (batch.expiryDate && batch.expiryDate < today) problems.push("This batch has expired. Refuse it and tell the supplier.");
  if (batch.problem) {
    const rejected = wholeNumber(batch.rejectedPacks || "0");
    if (rejected === null || (packs !== null && rejected > packs)) problems.push("Rejected packs: from 0 up to the packs delivered.");
    if ((rejected ?? 0) > 0 && !batch.rejectReason) problems.push("Choose why packs were rejected.");
    if (!batch.rejectReason && (rejected ?? 0) === 0) problems.push("Choose what was wrong, or untick the problem.");
    if (batch.rejectNote.length > 300) problems.push("The note can be at most 300 characters.");
  }
  if (batch.invoicePackCost.trim() && !/^\d{1,7}(\.\d{1,2})?$/.test(batch.invoicePackCost.trim())) {
    problems.push("Invoice price per pack: rands and cents, for example 183.75.");
  }
  if (line.coldChain) {
    const temperature = Number(batch.temperatureC);
    if (!batch.temperatureC.trim() || !Number.isFinite(temperature) || temperature < -30 || temperature > 60) {
      problems.push("Record the temperature it arrived at (°C).");
    } else if ((temperature < 2 || temperature > 8 || !batch.coldBoxIntact) && !batch.problem) {
      problems.push("Outside 2-8 °C or a damaged cold box: tick “Problem with this batch” and say how many packs you keep.");
    }
  }
  if (line.serialTracked && serialsOf(batch).length !== keptOf(batch) * line.unitsPerPack) {
    problems.push(`Enter one serial number for each of the ${keptOf(batch) * line.unitsPerPack} units kept.`);
  }
  return problems;
}

export function validate(form: ReceiveForm, invoiceNumber: string, checkedBy: string, drafts: Drafts, today: string): Problems {
  const messages: string[] = [];
  const batches: Record<string, string[]> = {};
  const lines: Record<string, string> = {};
  if (!invoiceNumber.trim()) messages.push("Enter the supplier's invoice or delivery note number.");
  else if (invoiceNumber.trim().length > 100) messages.push("The invoice or delivery note number can be at most 100 characters.");
  if (checkedBy.trim().length > 200) messages.push("Checked by can be at most 200 characters.");
  let any = false;
  for (const line of form.lines) {
    const lineBatches = drafts[line.lineId] ?? [];
    if (lineBatches.length === 0) continue;
    any = true;
    for (const batch of lineBatches) {
      const found = batchProblems(line, batch, today);
      if (found.length > 0) batches[batch.key] = found;
    }
    const kept = tally(lineBatches).kept;
    if (kept > line.owedPacks) {
      lines[line.lineId] = `Keeping ${kept} ${kept === 1 ? "pack" : "packs"}, but only ${line.owedPacks} ${line.owedPacks === 1 ? "is" : "are"} still owed. Reject the extra, or receive it on the ordinary Receive screen.`;
    }
  }
  if (!any) messages.push("Add what arrived for at least one product.");
  if (Object.keys(batches).length > 0 || Object.keys(lines).length > 0) messages.push("Check the highlighted products.");
  return { messages, batches, lines };
}

function batchPayload(batch: BatchDraft): BatchPayload {
  const rejected = rejectedOf(batch);
  return {
    lotNumber: batch.lotNumber.trim() || null,
    expiryDate: batch.expiryDate || null,
    packs: packsOf(batch),
    rejectedPacks: rejected,
    rejectReason: batch.problem && batch.rejectReason ? batch.rejectReason : null,
    rejectNote: batch.problem ? batch.rejectNote.trim() || null : null,
    temperatureC: batch.temperatureC.trim() ? Number(batch.temperatureC) : null,
    coldBoxIntact: batch.temperatureC.trim() ? batch.coldBoxIntact : null,
    serialNumbers: serialsOf(batch),
    invoicePackCost: batch.invoicePackCost.trim() ? Number(batch.invoicePackCost) : null,
  };
}

export function toPayload(form: ReceiveForm, invoiceNumber: string, checkedBy: string, drafts: Drafts): ReceivePayload {
  return {
    version: form.version,
    invoiceNumber: invoiceNumber.trim(),
    checkedByName: checkedBy.trim() || null,
    lines: form.lines
      .filter((line) => (drafts[line.lineId] ?? []).length > 0)
      .map((line) => ({ lineId: line.lineId, batches: drafts[line.lineId].map(batchPayload) })),
  };
}

/** "Receive everything owed": one batch per line still owed, its packs filled in. Lines already entered are left alone. */
export function fillOwed(form: ReceiveForm, drafts: Drafts): Drafts {
  const next = { ...drafts };
  for (const line of form.lines) {
    if (line.owedPacks > 0 && (next[line.lineId] ?? []).length === 0) next[line.lineId] = [blankBatch(line.owedPacks)];
  }
  return next;
}

export function enteredAnything(drafts: Drafts, invoiceNumber: string, checkedBy: string): boolean {
  return !!invoiceNumber.trim() || !!checkedBy.trim() || Object.values(drafts).some((batches) => batches.length > 0);
}
