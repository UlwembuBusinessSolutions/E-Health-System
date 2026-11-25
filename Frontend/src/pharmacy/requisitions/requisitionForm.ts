import type {
  FormOptions,
  FormProduct,
  RequisitionDetail,
  RequisitionPayload,
  RequisitionPriority,
} from "@/shared/api/pharmacyRequisitions";

/** One line as the form edits it; quantity is text so a cleared box stays empty while typing. */
export interface FormLine {
  productId: string;
  code: string;
  name: string;
  unit: string;
  wardHas: number;
  min: number | null;
  max: number | null;
  suggested: number | null;
  unitCost: number;
  quantity: string;
  reason: string;
}

export interface RequisitionForm {
  demanderId: string;
  priority: RequisitionPriority;
  requiredBy: string;
  offScheduleReason: string;
  lines: FormLine[];
}

const DAY_MS = 86_400_000;

export function isoDay(offsetDays = 0): string {
  const date = new Date(Date.now() + offsetDays * DAY_MS);
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;
}

export function blankForm(demanderId = ""): RequisitionForm {
  return { demanderId, priority: "ROUTINE", requiredBy: isoDay(7), offScheduleReason: "", lines: [] };
}

export function lineFromProduct(product: FormProduct, quantity?: number): FormLine {
  const start = quantity ?? (product.suggested && product.suggested > 0 ? product.suggested : 1);
  return {
    productId: product.productId, code: product.code, name: product.name, unit: product.unit, wardHas: product.wardHas,
    min: product.min, max: product.max, suggested: product.suggested, unitCost: product.unitCost,
    quantity: String(start), reason: "",
  };
}

export function formFromDetail(detail: RequisitionDetail): RequisitionForm {
  return {
    demanderId: detail.demander.id,
    priority: detail.priority,
    requiredBy: detail.requiredBy,
    offScheduleReason: detail.offScheduleReason ?? "",
    lines: detail.lines.map((l) => ({
      productId: l.productId, code: l.code, name: l.name, unit: l.unit, wardHas: l.wardHas, min: l.min, max: l.max,
      suggested: l.max === null ? null : Math.max(0, l.max - l.wardHas), unitCost: l.unitCost,
      quantity: String(l.requested), reason: l.reason ?? "",
    })),
  };
}

export function quantityOf(line: FormLine): number {
  const n = Number(line.quantity);
  return Number.isInteger(n) ? n : 0;
}

export function totalValue(form: RequisitionForm): number {
  return form.lines.reduce((sum, line) => sum + quantityOf(line) * line.unitCost, 0);
}

/** Routine requisitions off the demander's schedule need a reason; urgent ones say why by their priority. */
export function needsScheduleReason(form: RequisitionForm, options: FormOptions | undefined): boolean {
  return !!options && !options.schedule.onSchedule && form.priority === "ROUTINE";
}

/** What stops the form being submitted, in the order the requester fixes it. */
export function validate(form: RequisitionForm, options: FormOptions | undefined, submitting: boolean): string[] {
  const problems: string[] = [];
  if (!form.demanderId) problems.push("Choose the demander asking for the stock.");
  if (!form.requiredBy) problems.push("Give the date the stock is required by.");
  else if (form.requiredBy < isoDay(0)) problems.push("The required-by date can't be in the past.");
  if (form.lines.some((line) => quantityOf(line) < 1)) problems.push("Every quantity must be 1 or more.");
  if (submitting) {
    if (form.lines.length === 0) problems.push("Add at least one product.");
    if (needsScheduleReason(form, options) && !form.offScheduleReason.trim()) {
      problems.push("Give a reason for sending it on a day that isn't the ward's requisition day.");
    }
    const max = options?.demander.maxValue;
    if (max && max > 0 && totalValue(form) > max) problems.push("The requisition is above the ward's maximum value.");
  }
  return problems;
}

export function toPayload(form: RequisitionForm, submit: boolean): RequisitionPayload {
  return {
    demanderId: form.demanderId,
    priority: form.priority,
    requiredBy: form.requiredBy,
    offScheduleReason: form.offScheduleReason.trim() || null,
    lines: form.lines.map((line) => ({ productId: line.productId, quantity: quantityOf(line), reason: line.reason.trim() || null })),
    submit,
  };
}
