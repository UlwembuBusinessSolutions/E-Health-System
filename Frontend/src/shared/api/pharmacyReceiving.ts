import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import type { ReceiptFlagReason } from "./pharmacyLedger";

// Goods-received receipts, backed by co.ehealth.platform.pharmacy.stock
// (POST /receipts). Reading receipts back is in pharmacyLedger.ts; suppliers
// are in pharmacySuppliers.ts.

const BASE = "/api/v1/pharmacy";

// ---------------------------------------------------------------------------
// Receiving
// ---------------------------------------------------------------------------

export interface ReceiptLineFlag {
  reason: ReceiptFlagReason;
  note: string;
  /** Units that go on the shelf; `received - accepted` is rejected and never stocked. */
  acceptedQuantity: number;
}

export interface PostReceiptLine {
  productId: string;
  lotNumber?: string;
  /** Always a full calendar day (`YYYY-MM-DD`). Required for expiry-tracked products. */
  expiryDate?: string;
  expiryPrecision?: "DAY";
  packs?: number;
  packSizeUsed?: number;
  /** Units that ARRIVED. Accepted units are `flag.acceptedQuantity` when flagged, else this. */
  baseQuantity: number;
  /** One per unit for serial-tracked products; the first `acceptedQuantity` are stocked. */
  serialNumbers?: string[];
  temperatureC?: number;
  coldBoxIntact?: boolean;
  flag?: ReceiptLineFlag;
}

export interface PostReceiptPayload {
  facilityId: string;
  supplierId: string;
  invoiceNumber?: string;
  lines: PostReceiptLine[];
}

export interface PostedReceipt {
  id: string;
  receiptNumber: string;
}

// One idempotency key per submit ATTEMPT: the caller reuses it when retrying
// the same attempt so a double-click or a network retry can never post the
// receipt twice (PharmacyStockLedgerService's own why-note on why the key has
// to come from the caller, not be derived from body content).
export function postReceipt(payload: PostReceiptPayload, idempotencyKey: string): Promise<PostedReceipt> {
  return apiClient.post<PostedReceipt>(`${BASE}/receipts`, payload, {
    headers: { ...tenantAuthHeaders(), "Idempotency-Key": idempotencyKey },
  });
}
