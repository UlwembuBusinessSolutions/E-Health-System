import type { PostReceiptLine, PostReceiptPayload } from "@/shared/api/pharmacyReceiving";
import type { ReceiptLineDraft } from "./receiptTypes";
import {
  acceptedQuantity,
  parseTemperature,
  receivedQuantity,
  trackingModeOf,
  unitsPerPack,
} from "./receiptValidation";

// Serial products retain their unit identities. Every other receipt preserves
// the supplier lot and full expiry for traceability, including quantity-only
// catalogue products.
function toPostLine(line: ReceiptLineDraft): PostReceiptLine {
  const { product } = line;
  const mode = trackingModeOf(product);
  const result: PostReceiptLine = { productId: product.id, baseQuantity: receivedQuantity(line) };

  if (unitsPerPack(product) > 1 && mode !== "SERIAL") {
    result.packs = line.packs;
    result.packSizeUsed = unitsPerPack(product);
  }
  if (mode === "LOT") {
    result.lotNumber = line.lotNumber.trim();
    result.expiryDate = line.expiryDate;
    result.expiryPrecision = "DAY";
  }
  if (mode === "SERIAL") result.serialNumbers = line.serials;
  if (product.coldChain) {
    result.temperatureC = parseTemperature(line.temperature) ?? undefined;
    result.coldBoxIntact = line.coldBoxIntact ?? undefined;
  }
  if (line.flag?.reason) {
    result.flag = {
      reason: line.flag.reason,
      note: line.flag.note.trim(),
      acceptedQuantity: acceptedQuantity(line),
    };
  }
  return result;
}

export interface ReceiptFormValues {
  facilityId: string;
  supplierId: string;
  invoiceNumber: string;
  lines: ReceiptLineDraft[];
}

export function buildReceiptPayload(values: ReceiptFormValues): PostReceiptPayload {
  const invoiceNumber = values.invoiceNumber.trim();
  return {
    facilityId: values.facilityId,
    supplierId: values.supplierId,
    invoiceNumber: invoiceNumber || undefined,
    lines: values.lines.map(toPostLine),
  };
}
