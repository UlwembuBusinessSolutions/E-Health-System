import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import { queryString } from "./queryString";
import type { DeliveryStatus, OrderType, PurchaseOrderDetail, PurchaseOrderStatus } from "./pharmacyPurchaseOrders";

// Pharmacy > Ordering and Receiving > Receive orders, backed by
// co.ehealth.platform.pharmacy.purchasing (PurchaseOrderReceivingController).
// A GRN receives a delivery against a posted purchase order: it is an ordinary
// stock receipt linked to the order, so the stock goes on the shelf by batch
// and expiry as soon as it is issued.

const BASE = "/api/v1/pharmacy";
const auth = () => ({ headers: tenantAuthHeaders() });

export type RejectReason = "DAMAGED" | "SHORT" | "WRONG_ITEM" | "NEAR_EXPIRY";

export interface ReceiveFormLine {
  lineId: string;
  lineNo: number;
  productId: string;
  productName: string;
  productCode: string | null;
  unitsPerPack: number;
  approvedPacks: number;
  receivedPacks: number;
  owedPacks: number;
  packCost: number;
  expiryTracked: boolean;
  coldChain: boolean;
  serialTracked: boolean;
}

export interface ReceiveForm {
  orderId: string;
  number: string;
  status: PurchaseOrderStatus;
  deliveryStatus: DeliveryStatus;
  facilityId: string;
  clinic: string;
  supplierId: string;
  supplier: string;
  supplierCode: string | null;
  orderType: OrderType | null;
  voucherNumber: string | null;
  expectedDelivery: string | null;
  overdue: boolean;
  postedAt: string | null;
  postedByName: string | null;
  version: number;
  lines: ReceiveFormLine[];
  canReceive: boolean;
  blockedReason: string | null;
}

export interface BatchPayload {
  lotNumber: string | null;
  expiryDate: string | null;
  packs: number;
  rejectedPacks: number;
  rejectReason: RejectReason | null;
  rejectNote: string | null;
  temperatureC: number | null;
  coldBoxIntact: boolean | null;
  serialNumbers: string[];
  invoicePackCost: number | null;
}

export interface ReceivePayload {
  version: number;
  invoiceNumber: string;
  checkedByName: string | null;
  lines: { lineId: string; batches: BatchPayload[] }[];
}

export interface GrnBatch {
  lotNumber: string;
  expiryDate: string | null;
  deliveredPacks: number;
  acceptedPacks: number;
  rejectedPacks: number;
  flagReason: RejectReason | null;
  flagNote: string | null;
  temperatureC: number | null;
  coldBoxIntact: boolean | null;
  invoicePackCost: number | null;
}

export interface GrnLine {
  orderLineId: string;
  lineNo: number;
  productName: string;
  productCode: string | null;
  unitsPerPack: number;
  approvedPacks: number;
  packCost: number;
  acceptedPacks: number;
  rejectedPacks: number;
  value: number;
  receivedPacksToDate: number;
  owedPacksNow: number;
  priceDiffers: boolean;
  batches: GrnBatch[];
}

export interface Grn {
  id: string;
  number: string;
  reversed: boolean;
  receivedAt: string;
  receivedByName: string;
  checkedByName: string | null;
  invoiceNumber: string | null;
  reversedAt: string | null;
  reversedByName: string | null;
  reversalReason: string | null;
  facilityId: string;
  clinic: string | null;
  supplier: string | null;
  supplierCode: string | null;
  orderId: string;
  orderNumber: string;
  voucherNumber: string | null;
  orderType: OrderType | null;
  orderDeliveryStatus: DeliveryStatus;
  expectedDelivery: string | null;
  /** What the whole order still owes now, across all its lines (0 once received or closed short). */
  orderOwedPacks: number;
  lines: GrnLine[];
  acceptedPacks: number;
  rejectedPacks: number;
  value: number;
  canReverse: boolean;
  reverseBlockedReason: string | null;
}

export type GrnStatusFilter = "ALL" | "POSTED" | "REVERSED";

export interface GrnRow {
  id: string;
  number: string;
  receivedAt: string;
  receivedByName: string;
  invoiceNumber: string | null;
  reversed: boolean;
  clinic: string;
  supplier: string | null;
  supplierCode: string | null;
  orderId: string;
  orderNumber: string;
  voucherNumber: string | null;
  orderType: OrderType | null;
  orderDeliveryStatus: DeliveryStatus;
  lines: number;
  packs: number;
  rejectedPacks: number;
  value: number;
}

export interface GrnPage {
  items: GrnRow[];
  page: number;
  size: number;
  total: number;
  hasMore: boolean;
  counts: Record<GrnStatusFilter, number>;
  /** Value of the posted (not reversed) GRNs that match the filters, at the orders' pack costs. */
  postedValue: number;
}

export interface GrnFilters {
  facilityId?: string;
  supplierId?: string;
  status?: GrnStatusFilter;
  from?: string;
  to?: string;
  q?: string;
  page?: number;
  size?: number;
}

export function getReceiveForm(orderId: string): Promise<ReceiveForm> {
  return apiClient.get(`${BASE}/purchase-orders/${orderId}/receive-form`, auth());
}

/** Issues a GRN. The key is the same for every retry of one attempt, so a double click never receives twice. */
export function receiveOrder(orderId: string, payload: ReceivePayload, idempotencyKey: string): Promise<Grn> {
  return apiClient.post(`${BASE}/purchase-orders/${orderId}/receipts`, payload, {
    headers: { ...tenantAuthHeaders(), "Idempotency-Key": idempotencyKey },
  });
}

export function closeOrderShort(orderId: string, version: number, reason: string): Promise<PurchaseOrderDetail> {
  return apiClient.post(`${BASE}/purchase-orders/${orderId}/close-short`, { version, reason }, auth());
}

export function listGrns(filters: GrnFilters): Promise<GrnPage> {
  return apiClient.get(`${BASE}/grns?${queryString({ ...filters })}`, auth());
}

export function getGrn(receiptId: string): Promise<Grn> {
  return apiClient.get(`${BASE}/grns/${receiptId}`, auth());
}

export function reverseGrn(receiptId: string, reason: string): Promise<Grn> {
  return apiClient.post(`${BASE}/grns/${receiptId}/reverse`, { reason }, auth());
}
