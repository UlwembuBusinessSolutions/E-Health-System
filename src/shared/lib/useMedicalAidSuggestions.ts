import { useQuery } from "@tanstack/react-query";
import { listMedicalAidProviders } from "@/shared/api/patientRegistration";
import { medicalAidSuggestions } from "./patientOptions";

export const MEDICAL_AID_PROVIDERS_KEY = ["medical-aid-providers"] as const;

// Suggestions for a medical aid provider field: the schemes already given for
// patients here plus the common ones. Falls back to the common ones offline.
export function useMedicalAidSuggestions(enabled = true): string[] {
  const query = useQuery({
    queryKey: MEDICAL_AID_PROVIDERS_KEY,
    queryFn: listMedicalAidProviders,
    enabled,
    staleTime: 60_000,
  });
  return medicalAidSuggestions(query.data ?? []);
}
