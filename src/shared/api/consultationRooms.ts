import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";

// Settings -> Consultation rooms (ConsultationRoomController). Each clinic or
// hospital has its own rooms; a room is switched off rather than deleted.

export interface ConsultationRoom {
  id: string;
  facilityId: string;
  name: string;
  description: string | null;
  sortOrder: number;
  active: boolean;
}

export const consultationRoomsKey = (facilityId?: string) => ["consultation-rooms", facilityId ?? "all"] as const;

// One clinic's rooms, or every clinic's when facilityId is left out.
export async function listConsultationRooms(facilityId?: string, includeInactive = false): Promise<ConsultationRoom[]> {
  const params = new URLSearchParams();
  if (facilityId) params.set("facilityId", facilityId);
  if (includeInactive) params.set("includeInactive", "true");
  const response = await apiClient.get<{ items: ConsultationRoom[] }>(`/api/v1/consultation-rooms?${params}`, {
    headers: tenantAuthHeaders(),
  });
  return response.items;
}

export async function createConsultationRoom(payload: {
  facilityId: string;
  name: string;
  description: string | null;
}): Promise<ConsultationRoom> {
  return apiClient.post<ConsultationRoom>("/api/v1/admin/consultation-rooms", payload, { headers: tenantAuthHeaders() });
}

export async function updateConsultationRoom(
  id: string,
  payload: { name: string; description: string | null; active: boolean },
): Promise<ConsultationRoom> {
  return apiClient.put<ConsultationRoom>(`/api/v1/admin/consultation-rooms/${id}`, payload, { headers: tenantAuthHeaders() });
}
