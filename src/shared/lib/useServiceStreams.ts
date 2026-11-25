import { useMemo } from "react";
import { useQuery } from "@tanstack/react-query";
import { listServiceStreams, type ServiceStreamInfo } from "@/shared/api/serviceStreams";
import type { QueueLane } from "@/shared/api/queue";
import { PHARMACY_LETTER, type LaneInfo } from "./queueStreams";

export const SERVICE_STREAMS_KEY = ["service-streams"] as const;

// "CHRONIC_CARE" -> "Chronic care", for a code the list doesn't know (yet).
export function humanizeStreamCode(code: string): string {
  return code.charAt(0) + code.slice(1).toLowerCase().replace(/_/g, " ");
}

export function streamName(streams: ServiceStreamInfo[] | undefined, code: string | null | undefined): string {
  if (!code) return "";
  return streams?.find((s) => s.code === code)?.name ?? humanizeStreamCode(code);
}

// The queue streams from Settings -> Streams, with lookups by code. `active`
// is what pickers offer; `all` (switched-off streams too) names old tickets
// and visits. Lanes: walk-ins first (they need reception), then the streams,
// then the pharmacy.
export function useServiceStreams() {
  const query = useQuery({ queryKey: SERVICE_STREAMS_KEY, queryFn: listServiceStreams, staleTime: 5 * 60_000 });
  return useMemo(() => {
    const all = query.data ?? [];
    const byCode = new Map(all.map((s) => [s.code, s]));
    const active = all.filter((s) => s.active);
    const lanes: LaneInfo[] = [
      { value: "REGISTRATION", label: "Awaiting registration", letter: null },
      ...active.map((s) => ({ value: s.code as QueueLane, label: s.name, letter: s.ticketLetter })),
      { value: "PHARMACY", label: "Pharmacy", letter: PHARMACY_LETTER },
    ];
    return {
      isLoading: query.isLoading,
      isError: query.isError,
      all,
      active,
      lanes,
      get: (code: string | null | undefined) => (code ? byCode.get(code) : undefined),
      label: (code: string | null | undefined) => streamName(all, code),
      letter: (code: string | null | undefined) => (code ? byCode.get(code)?.ticketLetter ?? "" : ""),
      colour: (code: string | null | undefined) => (code ? byCode.get(code)?.colour : undefined),
    };
  }, [query.data, query.isLoading, query.isError]);
}
