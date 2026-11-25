import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";

// Settings -> Streams (ServiceStreamController). A stream's code never changes
// (visits and tickets store it); its name, ticket letter and colour can.

export interface ServiceSubStream {
  id: string;
  streamCode: string;
  name: string;
  sortOrder: number;
  active: boolean;
}

export interface ServiceStreamInfo {
  code: string;
  name: string;
  description: string | null;
  ticketLetter: string;
  colour: string;
  sortOrder: number;
  active: boolean;
  subStreams: ServiceSubStream[];
}

// Every stream, switched-off ones included (old tickets and visits still name
// them); pickers offer only the active ones.
export async function listServiceStreams(): Promise<ServiceStreamInfo[]> {
  const response = await apiClient.get<{ items: ServiceStreamInfo[] }>("/api/v1/service-streams?includeInactive=true", {
    headers: tenantAuthHeaders(),
  });
  return response.items;
}

export interface StreamPayload {
  name: string;
  description: string | null;
  ticketLetter: string;
  colour: string;
  sortOrder?: number | null;
  active?: boolean;
}

export async function createServiceStream(payload: StreamPayload): Promise<ServiceStreamInfo> {
  return apiClient.post<ServiceStreamInfo>("/api/v1/admin/service-streams", payload, { headers: tenantAuthHeaders() });
}

export async function updateServiceStream(code: string, payload: StreamPayload): Promise<void> {
  await apiClient.put(`/api/v1/admin/service-streams/${encodeURIComponent(code)}`, payload, {
    headers: tenantAuthHeaders(),
  });
}

export interface SubStreamPayload {
  name: string;
  sortOrder?: number | null;
  active?: boolean;
}

export async function createSubStream(streamCode: string, payload: SubStreamPayload): Promise<ServiceSubStream> {
  return apiClient.post<ServiceSubStream>(
    `/api/v1/admin/service-streams/${encodeURIComponent(streamCode)}/sub-streams`,
    payload,
    { headers: tenantAuthHeaders() },
  );
}

export async function updateSubStream(streamCode: string, id: string, payload: SubStreamPayload): Promise<ServiceSubStream> {
  return apiClient.put<ServiceSubStream>(
    `/api/v1/admin/service-streams/${encodeURIComponent(streamCode)}/sub-streams/${id}`,
    payload,
    { headers: tenantAuthHeaders() },
  );
}
