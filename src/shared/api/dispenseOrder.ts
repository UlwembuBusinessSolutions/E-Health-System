import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import { queryString } from "./queryString";
import type { LotQuantity, WitnessCredentials } from "./pharmacy";

// Pharmacy → Dispensing, as Tshwane has it: the list of the day's
// prescriptions (Dispensing) and the order page (Dispensing/order/{id}).
// Backed by co.ehealth.platform.pharmacy.dispensing.DispenseOrderController.

const h = () => ({ headers: tenantAuthHeaders() });

export type DispensingState = "WAITING" | "DONE" | "RETURNED" | "ALL";

export interface DispensingRow {
  prescriptionId: string;
  serialNumber: string;
  status: string;
  state: Exclude<DispensingState, "ALL">;
  createdAt: string;
  patientId: string;
  patientName: string;
  mpiNumber: string;
  visitId: string;
  ticket: string | null;
  ticketStatus: string | null;
  clinicId: string | null;
  clinicName: string | null;
  prescriberName: string | null;
  items: number;
  itemsWaiting: number;
  totalCost: number | null;
  returnedAt: string | null;
  followUpDate: string | null;
  followUpTime: string | null;
}

export const dispensingListKey = (facilityId: string, from: string, to: string, state: string) =>
  ["dispensing-list", facilityId, from, to, state] as const;

export const listDispensing = (facilityId: string, from: string, to: string, state: DispensingState) =>
  apiClient.get<DispensingRow[]>(`/api/v1/pharmacy/dispensing?${queryString({ facilityId, from, to, state })}`, h());

export interface DispenseOrderHeader {
  prescriptionId: string;
  ticket: string | null;
  ticketStatus: string | null;
  pharmacyName: string | null;
  dispenserName: string | null;
  dispenserRegistration: string | null;
  canDispense: boolean;
  followUp: { appointmentId: string; date: string; time: string; reason: string | null; clinicName: string | null; status: string } | null;
  returned: { at: string; byName: string | null; note: string } | null;
  notDispensedReasons: string[];
}

export const dispenseOrderKey = (id: string) => ["dispense-order", id] as const;
export const getDispenseOrder = (id: string) => apiClient.get<DispenseOrderHeader>(`/api/v1/prescriptions/${id}/dispense-order`, h());

export interface OrderLine {
  itemId: string;
  allocations?: Array<{ batchId: string; quantity: number }>;
  /** Legacy single-batch fields remain accepted by the backend. */
  batchId?: string | null;
  quantity?: number | null;
  notDispensed?: boolean;
  notDispensedReason?: string | null;
  note?: string | null;
}

export interface OrderOutcome {
  prescriptionId: string;
  status: string;
  issued: Array<{ itemId: string; drugName: string; quantity: number; lots: Array<{ lot: { batchId: string; lotNumber: string; expiryDate: string | null }; quantity: number }>; stillOwed: number }>;
  notDispensed: Array<{ itemId: string; drugName: string; reason: string }>;
  collectionId: string | null;
  ticket: string | null;
  ticketClosed: boolean;
}

export const submitDispenseOrder = (
  id: string,
  body: { lines: OrderLine[]; notes: string | null; signature: string | null; witness?: Partial<WitnessCredentials> | null },
) => apiClient.post<OrderOutcome>(`/api/v1/prescriptions/${id}/dispense-order`, body, h());

export const returnPrescriptionToClinic = (id: string, note: string) =>
  apiClient.post<{ prescriptionId: string; clinicName: string | null; newTicket: string | null }>(
    `/api/v1/prescriptions/${id}/return-to-clinic`,
    { note },
    h(),
  );

export const callPrescriptionPatient = (id: string) =>
  apiClient.post<{ ticket: string; status: string }>(`/api/v1/prescriptions/${id}/call`, {}, h());

export type { LotQuantity };
