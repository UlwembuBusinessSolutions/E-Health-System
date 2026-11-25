import type {
  OrderProduct,
  OrderType,
  PurchaseOrderDetail,
  SavePurchaseOrder,
} from "@/shared/api/pharmacyPurchaseOrders";

// The order form as the screen edits it: free text while typing, checked and
// turned into the request on save. The server prices and sizes every line from
// the catalogue; the figures here are the same rules, shown as you type.

export interface FormLine {
  productId: string;
  name: string;
  code: string | null;
  unitsPerPack: number;
  packCost: number;
  onHand: number;
  onOrder: number;
  minimum: number | null;
  maximum: number | null;
  suggestedPacks: number | null;
  packs: string;
  aboveMaxReason: string;
}

export interface PurchaseOrderForm {
  facilityId: string;
  supplierId: string;
  orderType: OrderType | "";
  costCentreId: string;
  voucherNumber: string;
  expectedDelivery: string;
  charges: string;
  notes: string;
  lines: FormLine[];
}

export const MAX_PACKS = 99_999;

export function blankForm(facilityId: string, supplierId = ""): PurchaseOrderForm {
  return {
    facilityId,
    supplierId,
    orderType: "",
    costCentreId: "",
    voucherNumber: "",
    expectedDelivery: "",
    charges: "",
    notes: "",
    lines: [],
  };
}

/** A product added to the order starts at its suggestion (or 1), never Tshwane's 100. */
export function lineFromProduct(product: OrderProduct, packs?: number): FormLine {
  const start = packs ?? (product.suggestedPacks && product.suggestedPacks > 0 ? product.suggestedPacks : 1);
  return {
    productId: product.productId,
    name: product.name,
    code: product.code,
    unitsPerPack: product.unitsPerPack,
    packCost: product.packCost,
    onHand: product.onHand,
    onOrder: product.onOrder,
    minimum: product.minimum,
    maximum: product.maximum,
    suggestedPacks: product.suggestedPacks,
    packs: String(start),
    aboveMaxReason: "",
  };
}

export function formFromDetail(detail: PurchaseOrderDetail): PurchaseOrderForm {
  return {
    facilityId: detail.facilityId,
    supplierId: detail.supplier.id,
    orderType: detail.orderType ?? "",
    costCentreId: detail.account?.id ?? "",
    voucherNumber: detail.voucherNumber ?? "",
    expectedDelivery: detail.expectedDelivery ?? "",
    charges: detail.charges ? detail.charges.toFixed(2) : "",
    notes: detail.notes ?? "",
    lines: detail.lines.map((line) => ({
      productId: line.productId,
      name: line.productName,
      code: line.productCode,
      unitsPerPack: line.unitsPerPack,
      packCost: line.packCost,
      onHand: line.stock?.onHand ?? 0,
      onOrder: line.stock?.onOrder ?? 0,
      minimum: line.stock?.minimum ?? null,
      maximum: line.stock?.maximum ?? null,
      suggestedPacks: line.stock?.suggestedPacks ?? null,
      packs: String(line.packs),
      aboveMaxReason: line.aboveMaxReason ?? "",
    })),
  };
}

/** Whole packs typed, or null while the field is empty or not a number. */
export function packsOf(line: FormLine): number | null {
  if (!/^\d+$/.test(line.packs.trim())) return null;
  return Number(line.packs.trim());
}

/** Whether ordering this line takes the clinic past its maximum. No maximum: never. */
/**
 * Past the maximum by a whole pack or more: stock would reach the maximum even
 * without the last pack. Rounding the last pack up (as the suggestion does) is
 * fine. Same rule as the server.
 */
export function takesAboveMaximum(line: FormLine): boolean {
  const packs = packsOf(line);
  return line.maximum !== null && packs !== null && packs > 0
    && line.onHand + line.onOrder + (packs - 1) * line.unitsPerPack >= line.maximum;
}

export function lineValue(line: FormLine): number {
  return (packsOf(line) ?? 0) * line.packCost;
}

export function chargesOf(form: PurchaseOrderForm): number {
  const value = Number(form.charges);
  return form.charges.trim() === "" || Number.isNaN(value) ? 0 : value;
}

export interface Totals {
  lines: number;
  units: number;
  subtotal: number;
  charges: number;
  total: number;
}

export function totals(form: PurchaseOrderForm): Totals {
  const subtotal = round(form.lines.reduce((sum, line) => sum + lineValue(line), 0));
  const charges = chargesOf(form);
  return {
    lines: form.lines.length,
    units: form.lines.reduce((sum, line) => sum + (packsOf(line) ?? 0) * line.unitsPerPack, 0),
    subtotal,
    charges,
    total: round(subtotal + charges),
  };
}

export interface Problems {
  /** Shown at the top of the form. */
  messages: string[];
  /** Keyed by product, shown on the line. */
  lines: Record<string, string>;
}

/**
 * The same checks the server makes, so mistakes show before saving. Sending
 * for approval also needs the order type, the account when the clinic uses
 * accounts, and a reason on every line above the clinic's maximum.
 */
export function validate(form: PurchaseOrderForm, accountRequired: boolean, forApproval: boolean, today: string): Problems {
  const messages: string[] = [];
  const lines: Record<string, string> = {};
  if (!form.facilityId) messages.push("Choose the clinic.");
  if (!form.supplierId) messages.push("Choose the supplier.");
  if (form.lines.length === 0) messages.push("Add at least one product.");
  if (forApproval && !form.orderType) messages.push("Choose the order type.");
  if (forApproval && accountRequired && !form.costCentreId) messages.push("This clinic charges orders to an account. Choose the account.");
  if (form.expectedDelivery && form.expectedDelivery < today) messages.push("The expected delivery date can't be in the past.");
  const charges = form.charges.trim();
  if (charges && !/^\d{1,7}(\.\d{1,2})?$/.test(charges)) messages.push("Charges are rands and cents, for example 25.50.");
  else if (charges && Number(charges) > 1_000_000) messages.push("Charges can't be more than R 1,000,000.");
  if (form.voucherNumber.trim() && !/^[A-Za-z0-9][A-Za-z0-9 /._-]{0,39}$/.test(form.voucherNumber.trim())) {
    messages.push("A voucher number is up to 40 letters, digits, spaces and / . _ -.");
  }
  if (form.notes.length > 1000) messages.push("Notes can be at most 1,000 characters.");
  for (const line of form.lines) {
    const packs = packsOf(line);
    if (packs === null || packs < 1 || packs > MAX_PACKS) {
      lines[line.productId] = `Order between 1 and ${MAX_PACKS.toLocaleString("en-US")} packs.`;
    } else if (forApproval && takesAboveMaximum(line) && !line.aboveMaxReason.trim()) {
      lines[line.productId] = `This takes the clinic above its maximum of ${line.maximum} units. Give a reason, or order less.`;
    } else if (line.aboveMaxReason.length > 300) {
      lines[line.productId] = "The reason can be at most 300 characters.";
    }
  }
  if (Object.keys(lines).length > 0) messages.push("Check the highlighted lines.");
  return { messages, lines };
}

export function toPayload(form: PurchaseOrderForm, submit: boolean): SavePurchaseOrder {
  return {
    facilityId: form.facilityId,
    supplierId: form.supplierId,
    orderType: form.orderType || null,
    costCentreId: form.costCentreId || null,
    voucherNumber: form.voucherNumber.trim() || null,
    expectedDelivery: form.expectedDelivery || null,
    charges: form.charges.trim() ? Number(form.charges) : null,
    notes: form.notes.trim() || null,
    lines: form.lines.map((line) => ({
      productId: line.productId,
      packs: packsOf(line) ?? 0,
      aboveMaxReason: takesAboveMaximum(line) ? line.aboveMaxReason.trim() || null : null,
    })),
    submit,
  };
}

/** Today as YYYY-MM-DD in the browser's own time zone. */
export function isoToday(now = new Date()): string {
  const local = new Date(now.getTime() - now.getTimezoneOffset() * 60_000);
  return local.toISOString().slice(0, 10);
}

function round(value: number): number {
  return Math.round(value * 100) / 100;
}
