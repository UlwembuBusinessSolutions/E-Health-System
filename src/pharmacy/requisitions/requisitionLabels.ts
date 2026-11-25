import type { PillTone } from "@/shared/components/StatusPill";
import type { RequisitionFrequency, RequisitionDay } from "@/shared/api/pharmacyDemanders";
import type { RequisitionPriority, RequisitionRow, RequisitionStatus } from "@/shared/api/pharmacyRequisitions";
import { formatDate } from "@/pharmacy/lib/format";

export const STATUS_LABEL: Record<RequisitionStatus, string> = {
  DRAFT: "Draft",
  SUBMITTED: "Awaiting approval",
  APPROVED: "To issue",
  PART_ISSUED: "Part-issued",
  ISSUED: "Issued",
  DECLINED: "Declined",
  CANCELLED: "Cancelled",
};

export const STATUS_TONE: Record<RequisitionStatus, PillTone> = {
  DRAFT: "neutral",
  SUBMITTED: "neutral",
  APPROVED: "warning",
  PART_ISSUED: "warning",
  ISSUED: "success",
  DECLINED: "danger",
  CANCELLED: "neutral",
};

export const PRIORITY_LABEL: Record<RequisitionPriority, string> = {
  ROUTINE: "Routine",
  URGENT: "Urgent",
  EMERGENCY: "Emergency",
};

export const PRIORITY_TONE: Record<RequisitionPriority, PillTone> = {
  ROUTINE: "neutral",
  URGENT: "warning",
  EMERGENCY: "danger",
};

/** "Issued" for a requisition whose rest was closed reads "Issued · rest closed"; a fully closed one "Closed". */
export function statusText(status: RequisitionStatus, restClosed: boolean, issuedAnything = true): string {
  if (status === "ISSUED" && restClosed) return issuedAnything ? "Issued · rest closed" : "Closed";
  return STATUS_LABEL[status];
}

/** The one action a row offers, matched to what the requisition is waiting for. */
export function nextStep(row: Pick<RequisitionRow, "status">): string {
  switch (row.status) {
    case "DRAFT": return "Continue";
    case "SUBMITTED": return "Review";
    case "APPROVED": return "Issue";
    case "PART_ISSUED": return "Issue the rest";
    default: return "View";
  }
}

const DAY: Record<RequisitionDay, string> = {
  MONDAY: "Mondays", TUESDAY: "Tuesdays", WEDNESDAY: "Wednesdays", THURSDAY: "Thursdays", FRIDAY: "Fridays",
};

/** "Fortnightly · Tuesdays", "On demand". */
export function scheduleText(frequency: RequisitionFrequency | null, day: RequisitionDay | null): string {
  if (!frequency || frequency === "ON_DEMAND" || !day) return "On demand";
  const every = { WEEKLY: "Weekly", FORTNIGHTLY: "Fortnightly", MONTHLY: "Monthly, first" }[frequency];
  return `${every} · ${DAY[day]}`;
}

export function nextDueText(nextDue: string | null): string {
  return nextDue ? formatDate(nextDue) : "not set";
}

export const formatRands = (amount: number | null | undefined) =>
  amount === null || amount === undefined
    ? "—"
    : `R ${amount.toLocaleString("en-US", { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
