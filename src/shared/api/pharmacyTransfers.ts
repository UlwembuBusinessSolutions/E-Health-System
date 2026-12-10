import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";

const BASE = "/api/v1/pharmacy/transfers";

export interface TransferFacilityOption { id: string; name: string; type: string }

export function listTransferFacilities(sourceFacilityId: string): Promise<TransferFacilityOption[]> {
  return apiClient.get<TransferFacilityOption[]>(`${BASE}/facilities?facilityId=${encodeURIComponent(sourceFacilityId)}`, {
    headers: tenantAuthHeaders(),
  });
}

export interface TransferAllocation {
  allocationId: string;
  batchId: string;
  lotNumber: string;
  expiryDate: string | null;
  dispatchedQuantity: number;
  receivedQuantity: number | null;
  damagedQuantity: number | null;
  shortageQuantity: number;
  varianceNote: string | null;
}

export interface TransferLine {
  lineId: string;
  productId: string;
  productCode: string;
  productName: string;
  baseUnit: string;
  requestedQuantity: number;
  allocations: TransferAllocation[];
}

export interface StockTransfer {
  id: string;
  transferNumber: string;
  sourceFacilityId: string;
  sourceFacilityName: string;
  destinationFacilityId: string;
  destinationFacilityName: string;
  reason: string;
  status: "PENDING_APPROVAL" | "IN_TRANSIT" | "RECEIVED";
  initiatedByName: string;
  initiatedAt: string;
  approvedByName: string | null;
  approvedAt: string | null;
  receivedByName: string | null;
  receivedAt: string | null;
  dispatchTransactionId: string | null;
  receiptTransactionId: string | null;
  damageTransactionId: string | null;
  lines: TransferLine[];
}

export interface CreateStockTransferPayload {
  sourceFacilityId: string;
  destinationFacilityId: string;
  reason: string;
  lines: Array<{ productId: string; quantity: number }>;
}

export interface ReceiveStockTransferPayload {
  receivingFacilityId: string;
  lines: Array<{
    allocationId: string;
    receivedQuantity: number;
    damagedQuantity: number;
    varianceNote?: string;
  }>;
}

export function listStockTransfers(facilityId: string): Promise<StockTransfer[]> {
  return apiClient.get<StockTransfer[]>(`${BASE}?facilityId=${encodeURIComponent(facilityId)}`, {
    headers: tenantAuthHeaders(),
  });
}

export function createStockTransfer(payload: CreateStockTransferPayload): Promise<StockTransfer> {
  return apiClient.post<StockTransfer>(BASE, payload, { headers: tenantAuthHeaders() });
}

export function approveStockTransfer(transferId: string): Promise<StockTransfer> {
  return apiClient.post<StockTransfer>(`${BASE}/${encodeURIComponent(transferId)}/approve`, undefined, {
    headers: tenantAuthHeaders(),
  });
}

export function receiveStockTransfer(transferId: string, payload: ReceiveStockTransferPayload): Promise<StockTransfer> {
  return apiClient.post<StockTransfer>(`${BASE}/${encodeURIComponent(transferId)}/receive`, payload, {
    headers: tenantAuthHeaders(),
  });
}
