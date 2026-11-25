import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import { queryString } from "./queryString";

// Pharmacy > Ordering and Receiving > Purchase Orders, backed by
// co.ehealth.platform.pharmacy.purchasing (PurchaseOrderController): a clinic
// orders from a supplier, a registered pharmacist approves it with the
// voucher, and it is posted to the supplier. Receiving against it (GRNs) is in
// pharmacyReceivingOrders.ts.

const BASE = "/api/v1/pharmacy/purchase-orders";
const auth = () => ({ headers: tenantAuthHeaders() });

export type PurchaseOrderStatus = "DRAFT" | "PENDING_APPROVAL" | "APPROVED" | "POSTED" | "DECLINED" | "CANCELLED";
export type DeliveryStatus = "NOT_DUE" | "AWAITING" | "PART_RECEIVED" | "RECEIVED" | "CLOSED_SHORT";
export type OrderType = "DEPOT" | "DDV" | "BUY_OUT";
/** A list filter: a status; posted orders still owed a delivery; the late ones; or those part received. */
export type PurchaseOrderFilterStatus = PurchaseOrderStatus | "AWAITING_DELIVERY" | "OVERDUE" | "PART_RECEIVED";
export type PurchaseOrderEventKind = "CREATED" | "EDITED" | "SUBMITTED" | "APPROVED" | "DECLINED" | "POSTED" | "CANCELLED" | "EMAILED"
  | "RECEIVED" | "RECEIPT_REVERSED" | "CLOSED_SHORT";

export interface PurchaseOrderRow {
  id: string;
  number: string;
  clinic: string;
  supplier: string;
  supplierCode: string | null;
  orderType: OrderType | null;
  voucherNumber: string | null;
  account: string | null;
  lines: number;
  total: number;
  createdAt: string;
  createdByName: string;
  postedAt: string | null;
  status: PurchaseOrderStatus;
  deliveryStatus: DeliveryStatus;
  expectedDelivery: string | null;
  /** Posted, still owed, and its expected delivery date (at the clinic) has passed. */
  overdue: boolean;
  /** Whole packs the supplier still owes; 0 unless the order is posted and still owed. */
  owedPacks: number;
}

export interface PurchaseOrderPage {
  items: PurchaseOrderRow[];
  page: number;
  size: number;
  total: number;
  hasMore: boolean;
  counts: Record<"ALL" | PurchaseOrderFilterStatus, number>;
}

export interface PurchaseOrderFilters {
  facilityId?: string;
  supplierId?: string;
  status?: PurchaseOrderFilterStatus;
  orderType?: OrderType;
  from?: string;
  to?: string;
  q?: string;
  page?: number;
  size?: number;
}

export interface Option {
  id: string;
  label: string;
}

export interface FormClinic {
  id: string;
  name: string;
  type: string;
  home: boolean;
  /** A closed clinic keeps its orders but can't raise new ones. */
  active: boolean;
}

export interface SupplierOption {
  id: string;
  name: string;
  code: string | null;
  isDefault: boolean;
  hasEmail: boolean;
}

export interface ClinicOptions {
  suppliers: SupplierOption[];
  accounts: Option[];
  accountRequired: boolean;
}

export interface FormOptions {
  clinics: FormClinic[];
  clinic: ClinicOptions | null;
  group1: Option[];
  group2: Option[];
  contracts: Option[];
}

export interface OrderProduct {
  productId: string;
  name: string;
  code: string;
  ecn: string | null;
  atc: string | null;
  group1: string | null;
  orderType: OrderType | null;
  unitsPerPack: number;
  packCost: number;
  linked: boolean;
  onHand: number;
  onOrder: number;
  minimum: number | null;
  maximum: number | null;
  suggestedPacks: number | null;
  belowMinimum: boolean;
}

export interface ProductPage {
  items: OrderProduct[];
  page: number;
  size: number;
  total: number;
  hasMore: boolean;
}

export interface ProductFilters {
  facilityId: string;
  supplierId?: string;
  orderType?: OrderType;
  q?: string;
  group1Id?: string;
  group2Id?: string;
  contractId?: string;
  atc?: string;
  linkedOnly?: boolean;
  belowMinimumOnly?: boolean;
  page?: number;
  size?: number;
}

export interface PreviousOrder {
  id: string;
  number: string;
  createdAt: string;
  lines: { product: OrderProduct; packs: number }[];
}

export interface LineStock {
  onHand: number;
  onOrder: number;
  minimum: number | null;
  maximum: number | null;
  suggestedPacks: number | null;
}

export interface PurchaseOrderLine {
  id: string;
  lineNo: number;
  productId: string;
  productName: string;
  productCode: string | null;
  unitsPerPack: number;
  packs: number;
  approvedPacks: number | null;
  units: number;
  packCost: number;
  value: number;
  aboveMaxReason: string | null;
  receivedUnits: number;
  receivedPacks: number;
  /** Packs the supplier still owes on a posted order; 0 otherwise. */
  owedPacks: number;
  stock: LineStock | null;
}

export interface PurchaseOrderEvent {
  occurredAt: string;
  kind: PurchaseOrderEventKind;
  actorName: string | null;
  detail: string | null;
}

export interface PurchaseOrderActions {
  canEdit: boolean;
  canSubmit: boolean;
  canCancel: boolean;
  canDecide: boolean;
  decisionBlockedReason: string | null;
  canPost: boolean;
  canReceive: boolean;
  canCloseShort: boolean;
}

/** A GRN received against the order. */
export interface PurchaseOrderDelivery {
  id: string;
  number: string;
  receivedAt: string;
  receivedByName: string;
  invoiceNumber: string | null;
  packs: number;
  value: number;
  reversed: boolean;
}

export interface PurchaseOrderDetail {
  id: string;
  number: string;
  status: PurchaseOrderStatus;
  deliveryStatus: DeliveryStatus;
  facilityId: string;
  clinic: string | null;
  supplier: { id: string; name: string; code: string | null; email: string | null; contactName: string | null };
  orderType: OrderType | null;
  account: { id: string; accountNumber: string; name: string } | null;
  accountRequired: boolean;
  voucherNumber: string | null;
  expectedDelivery: string | null;
  charges: number;
  notes: string | null;
  linesValue: number;
  total: number;
  createdBy: string;
  createdByName: string;
  createdAt: string;
  submittedAt: string | null;
  approvedByName: string | null;
  approvedAt: string | null;
  postedByName: string | null;
  postedAt: string | null;
  supplierEmailedTo: string | null;
  declinedByName: string | null;
  declinedAt: string | null;
  declineReason: string | null;
  cancelledByName: string | null;
  cancelledAt: string | null;
  cancelReason: string | null;
  version: number;
  lines: PurchaseOrderLine[];
  history: PurchaseOrderEvent[];
  approvers: string[];
  actions: PurchaseOrderActions;
  closedShortByName: string | null;
  closedShortAt: string | null;
  closeShortReason: string | null;
  deliveries: PurchaseOrderDelivery[];
}

export interface SaveLine {
  productId: string;
  packs: number;
  aboveMaxReason?: string | null;
}

export interface SavePurchaseOrder {
  requestId?: string;
  facilityId: string;
  supplierId: string;
  orderType?: OrderType | null;
  costCentreId?: string | null;
  voucherNumber?: string | null;
  expectedDelivery?: string | null;
  charges?: number | null;
  notes?: string | null;
  lines: SaveLine[];
  submit?: boolean;
  version?: number;
}

export function listPurchaseOrders(filters: PurchaseOrderFilters): Promise<PurchaseOrderPage> {
  return apiClient.get(`${BASE}?${queryString({ ...filters })}`, auth());
}

export function getPurchaseOrderForm(facilityId?: string): Promise<FormOptions> {
  return apiClient.get(`${BASE}/form?${queryString({ facilityId })}`, auth());
}

export function searchOrderProducts(filters: ProductFilters): Promise<ProductPage> {
  return apiClient.get(`${BASE}/form/products?${queryString({ ...filters })}`, auth());
}

/** The clinic's last order to the supplier, or null when there is none. */
export async function getPreviousOrder(facilityId: string, supplierId: string): Promise<PreviousOrder | null> {
  const result = await apiClient.get<PreviousOrder | undefined>(`${BASE}/previous?${queryString({ facilityId, supplierId })}`, auth());
  return result ?? null;
}

export function checkVoucher(voucher: string, excludeOrderId?: string): Promise<{ available: boolean }> {
  return apiClient.get(`${BASE}/voucher-check?${queryString({ voucher, excludeOrderId })}`, auth());
}

export function getPurchaseOrder(id: string): Promise<PurchaseOrderDetail> {
  return apiClient.get(`${BASE}/${id}`, auth());
}

export function createPurchaseOrder(payload: SavePurchaseOrder): Promise<PurchaseOrderDetail> {
  return apiClient.post(BASE, payload, auth());
}

export function updatePurchaseOrder(id: string, payload: SavePurchaseOrder): Promise<PurchaseOrderDetail> {
  return apiClient.put(`${BASE}/${id}`, payload, auth());
}

export function submitPurchaseOrder(id: string, version: number): Promise<PurchaseOrderDetail> {
  return apiClient.post(`${BASE}/${id}/submit`, { version }, auth());
}

export function cancelPurchaseOrder(id: string, version: number, reason: string | null): Promise<PurchaseOrderDetail> {
  return apiClient.post(`${BASE}/${id}/cancel`, { version, reason }, auth());
}

export function approvePurchaseOrder(
  id: string,
  version: number,
  voucherNumber: string,
  lines: { lineId: string; approvedPacks: number }[],
): Promise<PurchaseOrderDetail> {
  return apiClient.post(`${BASE}/${id}/approve`, { version, voucherNumber, lines }, auth());
}

export function declinePurchaseOrder(id: string, version: number, reason: string): Promise<PurchaseOrderDetail> {
  return apiClient.post(`${BASE}/${id}/decline`, { version, reason }, auth());
}

export function postPurchaseOrder(id: string, version: number, emailSupplier: boolean): Promise<PurchaseOrderDetail> {
  return apiClient.post(`${BASE}/${id}/post`, { version, emailSupplier }, auth());
}
