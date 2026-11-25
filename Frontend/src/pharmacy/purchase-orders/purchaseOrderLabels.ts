import type { PillTone } from "@/shared/components/StatusPill";
import type {
  DeliveryStatus,
  OrderType,
  PurchaseOrderEventKind,
  PurchaseOrderRow,
  PurchaseOrderStatus,
} from "@/shared/api/pharmacyPurchaseOrders";

export const STATUS_LABEL: Record<PurchaseOrderStatus, string> = {
  DRAFT: "Draft",
  PENDING_APPROVAL: "Awaiting approval",
  APPROVED: "Approved",
  POSTED: "Posted",
  DECLINED: "Declined",
  CANCELLED: "Cancelled",
};

export const STATUS_TONE: Record<PurchaseOrderStatus, PillTone> = {
  DRAFT: "neutral",
  PENDING_APPROVAL: "warning",
  APPROVED: "success",
  POSTED: "success",
  DECLINED: "danger",
  CANCELLED: "neutral",
};

export const DELIVERY_LABEL: Record<DeliveryStatus, string> = {
  NOT_DUE: "Not sent",
  AWAITING: "Awaiting delivery",
  PART_RECEIVED: "Part received",
  RECEIVED: "Received",
  CLOSED_SHORT: "Closed short",
};

export const DELIVERY_TONE: Record<DeliveryStatus, PillTone> = {
  NOT_DUE: "neutral",
  AWAITING: "warning",
  PART_RECEIVED: "warning",
  RECEIVED: "success",
  CLOSED_SHORT: "danger",
};

export const ORDER_TYPE_LABEL: Record<OrderType, string> = {
  DEPOT: "Regional Depot",
  DDV: "DDV",
  BUY_OUT: "Buy Out",
};

export const ORDER_TYPES: OrderType[] = ["DEPOT", "DDV", "BUY_OUT"];

export const EVENT_LABEL: Record<PurchaseOrderEventKind, string> = {
  CREATED: "Created",
  EDITED: "Edited",
  SUBMITTED: "Sent for approval",
  APPROVED: "Approved",
  DECLINED: "Declined",
  POSTED: "Posted to the supplier",
  CANCELLED: "Cancelled",
  EMAILED: "Email",
  RECEIVED: "Delivery received",
  RECEIPT_REVERSED: "GRN reversed",
  CLOSED_SHORT: "Closed short",
};

/** What someone opening the order from the list would do next. */
export function nextStep(row: Pick<PurchaseOrderRow, "status" | "deliveryStatus">): string {
  switch (row.status) {
    case "DRAFT":
      return "Finish draft";
    case "PENDING_APPROVAL":
      return "Review";
    case "APPROVED":
      return "Post";
    case "POSTED":
      return row.deliveryStatus === "AWAITING" || row.deliveryStatus === "PART_RECEIVED" ? "Receive" : "View";
    default:
      return "View";
  }
}

/** "R 1,248.40". The same format as the rest of the pharmacy screens. */
export function formatRands(amount: number | null | undefined): string {
  if (amount === null || amount === undefined) return "—";
  return `R ${amount.toLocaleString("en-US", { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}
