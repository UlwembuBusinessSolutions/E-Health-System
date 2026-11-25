import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import { queryString } from "./queryString";
import type { PagedResult } from "./types";
import type { ReceiptSummary } from "./pharmacyLedger";

// Pharmacy > Distributors > Suppliers, backed by
// co.ehealth.platform.pharmacy.supplier (SupplierController): the list,
// add / view / edit, contact persons, each clinic's default supplier, linked
// products and the supplier's purchase orders.

const BASE = "/api/v1/pharmacy/suppliers";
const auth = () => ({ headers: tenantAuthHeaders() });

/** ARCHIVED is shown as "Inactive": it cannot be ordered or received from. */
export type SupplierStatus = "ACTIVE" | "ARCHIVED";
export type SupplierType = "DEPOT" | "DIRECT" | "DDV" | "INTERNAL";

export const SUPPLIER_TYPES: Array<{ value: SupplierType; label: string }> = [
  { value: "DEPOT", label: "Depot" },
  { value: "DIRECT", label: "Direct" },
  { value: "DDV", label: "DDV" },
  { value: "INTERNAL", label: "Internal" },
];
export const supplierTypeLabel = (type: SupplierType | null) => SUPPLIER_TYPES.find((t) => t.value === type)?.label ?? "";

/** One supplier on a list. */
export interface Supplier {
  id: string;
  name: string;
  code: string | null;
  shortName: string | null;
  type: SupplierType | null;
  facilityId: string | null;
  clinicName: string | null;
  contactName: string | null;
  phone: string | null;
  email: string | null;
  status: SupplierStatus;
  /** Set on a supplier made inactive by a merge: the supplier it was merged into. */
  mergedIntoId: string | null;
  /** Products linked to this supplier. */
  productCount: number;
  purchaseOrders: number;
  /** Clinics this supplier is the default supplier for. */
  defaultFor: string[];
  createdAt: string;
}

/** What `GET /suppliers?facilityId=` adds: the reorder picture at that facility. */
export interface SupplierOrderInfo {
  /** Linked products that are low or out at the facility. */
  toOrderCount: number;
  lastOrderedAt: string | null;
}

export interface Address {
  street: string | null;
  suburb: string | null;
  city: string | null;
  postalCode: string | null;
  country: string | null;
}

/** Everything the Add / Edit Supplier form captures. */
export interface SupplierDetails {
  facilityId: string | null;
  name: string;
  shortName: string | null;
  code: string | null;
  type: SupplierType | null;
  contactName: string | null;
  phone: string | null;
  email: string | null;
  fax: string | null;
  generalAddress: Address;
  physicalAddress: Address;
  paymentAddress: Address;
  bankName: string | null;
  bankBranch: string | null;
  bankAccountNumber: string | null;
  bankAccountType: string | null;
  ediEnabled: boolean;
  notes: string | null;
}

/** One supplier in full, for the View and Edit pages. */
export interface SupplierView {
  id: string;
  details: SupplierDetails;
  clinicName: string | null;
  status: SupplierStatus;
  mergedIntoId: string | null;
  mergedIntoName: string | null;
  defaultFor: string[];
  stats: { linkedProducts: number; totalProducts: number; purchaseOrders: number };
  /** Sent back on save: a save made over someone else's change is refused. */
  version: number;
  createdAt: string;
  updatedAt: string | null;
}

export interface SupplierPayload extends SupplierDetails {
  /** The edit form's status switch; left out, the status stays as it is. */
  active?: boolean;
  /** Set once the user has seen a "looks similar" warning and chose to save anyway. */
  confirmDistinct?: boolean;
  /** The version the edit form loaded. */
  version?: number;
}

export interface SupplierContact {
  id: string;
  firstName: string;
  lastName: string;
  initials: string | null;
  position: string | null;
  cellPhone: string | null;
  email: string;
  phone: string;
  fax: string | null;
}
export type SupplierContactPayload = Omit<SupplierContact, "id">;

export interface LinkableProduct {
  id: string;
  description: string;
  icn: string;
  ecn: string | null;
  category: string | null;
  active: boolean;
  linked: boolean;
}

export interface SupplierPurchaseOrder {
  id: string;
  poNumber: string;
  clinicName: string;
  items: number;
  /** Packs x catalogue pack cost, for the lines that have one. */
  cost: number | null;
  orderedAt: string;
  orderedBy: string;
}

/**
 * A name collision comes back as 409 `{ code: "DUPLICATE_SUPPLIER", message, existing: {id, name}, similar }`
 * and surfaces on `ApiError.code / .existing / .similar` (see client.ts).
 */
export const DUPLICATE_SUPPLIER_CODE = "DUPLICATE_SUPPLIER";

export interface ListSuppliersParams {
  q?: string;
  status?: SupplierStatus;
  /** One clinic's suppliers. */
  clinicId?: string;
}

// The server caps a page at 100 suppliers. That is plenty for one pharmacy
// group, so the screens load them in one request and filter client-side.
const SUPPLIER_PAGE_SIZE = 100;

export async function listSuppliers(params: ListSuppliersParams = {}): Promise<Supplier[]> {
  const response = await apiClient.get<PagedResult<Supplier>>(
    `${BASE}?${queryString({ ...params, size: SUPPLIER_PAGE_SIZE })}`,
    auth(),
  );
  return response.items;
}

/** Id and name of every active supplier, for the "usual supplier" and receipt-filter pickers. */
export async function listSupplierOptions(): Promise<Pick<Supplier, "id" | "name">[]> {
  return listSuppliers({ status: "ACTIVE" });
}

export function getSupplier(id: string): Promise<SupplierView> {
  return apiClient.get<SupplierView>(`${BASE}/${id}`, auth());
}

/** The live duplicate check of the Add / Edit forms. */
export function checkSupplierAvailability(code: string, email: string, exceptId?: string) {
  return apiClient.get<{ codeTaken: boolean; emailTaken: boolean }>(
    `${BASE}/availability?${queryString({ code, email, exceptId })}`,
    auth(),
  );
}

export function createSupplier(payload: SupplierPayload): Promise<SupplierView> {
  return apiClient.post<SupplierView>(BASE, payload, auth());
}

export function updateSupplier(id: string, payload: SupplierPayload): Promise<SupplierView> {
  return apiClient.put<SupplierView>(`${BASE}/${id}`, payload, auth());
}

export function archiveSupplier(id: string): Promise<SupplierView> {
  return apiClient.post<SupplierView>(`${BASE}/${id}/archive`, undefined, auth());
}

export function reactivateSupplier(id: string): Promise<SupplierView> {
  return apiClient.post<SupplierView>(`${BASE}/${id}/reactivate`, undefined, auth());
}

/** Re-points everything of `sourceId` to `intoSupplierId`, makes the source inactive, and returns the survivor. */
export function mergeSuppliers(sourceId: string, intoSupplierId: string): Promise<SupplierView> {
  return apiClient.post<SupplierView>(`${BASE}/${sourceId}/merge`, { intoSupplierId }, auth());
}

/**
 * Makes the supplier its clinic's (or `facilityId`'s) default supplier. When the clinic already has
 * another, the answer is 409 with `fieldErrors.confirm === "replaceDefault"` until `force` is set.
 */
export function makeDefaultSupplier(id: string, facilityId: string | null, force: boolean): Promise<SupplierView> {
  return apiClient.post<SupplierView>(`${BASE}/${id}/default`, { facilityId, force }, auth());
}

export function listSupplierContacts(id: string): Promise<SupplierContact[]> {
  return apiClient.get<SupplierContact[]>(`${BASE}/${id}/contacts`, auth());
}

export function addSupplierContact(id: string, contact: SupplierContactPayload): Promise<SupplierContact> {
  return apiClient.post<SupplierContact>(`${BASE}/${id}/contacts`, contact, auth());
}

export function updateSupplierContact(id: string, contactId: string, contact: SupplierContactPayload) {
  return apiClient.put<SupplierContact>(`${BASE}/${id}/contacts/${contactId}`, contact, auth());
}

export function removeSupplierContact(id: string, contactId: string): Promise<void> {
  return apiClient.delete<void>(`${BASE}/${id}/contacts/${contactId}`, auth());
}

/** Every product, with whether this supplier supplies it. */
export function listSupplierProducts(id: string): Promise<LinkableProduct[]> {
  return apiClient.get<LinkableProduct[]>(`${BASE}/${id}/products`, auth());
}

export function changeSupplierProducts(id: string, link: string[], unlink: string[]) {
  return apiClient.put<{ linked: number; unlinked: number }>(`${BASE}/${id}/products`, { link, unlink }, auth());
}

/** The supplier's purchase orders between two dates (yyyy-mm-dd, inclusive). */
export function listSupplierPurchaseOrders(id: string, from: string, to: string): Promise<SupplierPurchaseOrder[]> {
  return apiClient.get<SupplierPurchaseOrder[]>(`${BASE}/${id}/purchase-orders?${queryString({ from, to })}`, auth());
}

/** A supplier's latest receipts, newest first. */
export async function listSupplierReceipts(supplierId: string): Promise<ReceiptSummary[]> {
  const response = await apiClient.get<PagedResult<ReceiptSummary>>(`${BASE}/${supplierId}/receipts`, auth());
  return response.items;
}
