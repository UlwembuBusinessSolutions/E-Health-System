import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { Camera, CheckCircle2, Circle, FolderOpen, Fingerprint, Globe, MapPin, Users } from "lucide-react";
import type { ComponentType } from "react";
import { listPatientDocuments, type CitizenshipStatus } from "@/shared/api/patients";
import { getFingerprints } from "@/shared/api/fingerprints";
import { usePatientClinics, usePatientProfile } from "./patientProfileView";

// Where each item is fixed on the patient record (element ids there).
export type ChecklistSection = "clinics" | "fingerprints" | "photo" | "registration-details";

interface Item {
  key: string;
  label: string;
  done: boolean;
  action: string;
  section: ChecklistSection;
  icon: ComponentType<{ className?: string }>;
}

// What a patient's registration is still missing: a file number at this
// clinic, fingerprints, a photo, the rest of their home address, citizenship
// and a next of kin. Shown after a patient from another clinic is added here,
// and at the top of their record until it's complete.
export function useRegistrationChecklist(patientId: string, citizenship: CitizenshipStatus, facilityId?: string) {
  const profile = usePatientProfile(patientId);
  const clinics = usePatientClinics(patientId);
  const fingerprints = useQuery({
    queryKey: ["fingerprints", "patient", patientId],
    queryFn: () => getFingerprints({ kind: "patient", id: patientId }),
  });
  const documents = useQuery({
    queryKey: ["patients", patientId, "documents"],
    queryFn: () => listPatientDocuments(patientId),
  });
  const loading = profile.isLoading || clinics.isLoading || fingerprints.isLoading || documents.isLoading;
  const details = profile.data?.profile;
  const here = facilityId ? clinics.data?.clinics.find((c) => c.facilityId === facilityId) : undefined;
  const items: Item[] = [
    ...(here
      ? [
          {
            key: "file",
            label: `File number at ${here.facilityName}`,
            done: !!here.fileNumber,
            action: "Add file number",
            section: "clinics" as const,
            icon: FolderOpen,
          },
        ]
      : []),
    {
      key: "fingerprints",
      label: "Fingerprints",
      // The record lists all ten fingers; done once any were captured.
      done: !!fingerprints.data?.fingers.some((f) => f.status === "CAPTURED"),
      action: "Capture fingerprints",
      section: "fingerprints",
      icon: Fingerprint,
    },
    {
      key: "photo",
      label: "Photo",
      done: !!documents.data?.some((d) => d.documentType === "PATIENT_PHOTO"),
      action: "Add a photo",
      section: "photo",
      icon: Camera,
    },
    {
      key: "address",
      label: "Suburb, city and province",
      done: !!(details?.suburb || details?.city) && !!details?.province,
      action: "Update details",
      section: "registration-details",
      icon: MapPin,
    },
    {
      key: "citizenship",
      label: "Citizenship",
      done: citizenship === "SA_CITIZEN" || !!details?.citizenshipCountry,
      action: "Update details",
      section: "registration-details",
      icon: Globe,
    },
    {
      key: "kin",
      label: "Next of kin",
      done: (profile.data?.nextOfKin.length ?? 0) > 0,
      action: "Add next of kin",
      section: "registration-details",
      icon: Users,
    },
  ];
  return { loading, items, missing: items.filter((i) => !i.done).length };
}

// The checklist itself. With onGo (on the record) each missing item acts in
// place; without it each links to the record at that section.
export function RegistrationChecklist({
  patientId,
  citizenship,
  facilityId,
  onGo,
}: {
  patientId: string;
  citizenship: CitizenshipStatus;
  facilityId?: string;
  onGo?: (section: ChecklistSection) => void;
}) {
  const { loading, items, missing } = useRegistrationChecklist(patientId, citizenship, facilityId);
  if (loading) return <p className="text-[13px] text-text-secondary">Checking their details…</p>;
  return (
    <div className="flex flex-col gap-2">
      <p className="text-[13px] font-medium text-text-secondary">
        {missing === 0
          ? "Their registration is complete."
          : `${items.length - missing} of ${items.length} done: complete what's missing while they're here.`}
      </p>
      <ul className="divide-y divide-border-subtle overflow-hidden rounded-xl border border-border-subtle">
        {items.map((item) => (
          <li key={item.key} className="flex items-center justify-between gap-3 px-3.5 py-2.5">
            <span className="flex min-w-0 items-center gap-2.5">
              {item.done ? (
                <CheckCircle2 className="size-4 shrink-0 text-success-500" aria-label="Done" />
              ) : (
                <Circle className="size-4 shrink-0 text-text-secondary" aria-label="Missing" />
              )}
              <item.icon className="size-4 shrink-0 text-text-secondary" aria-hidden />
              <span className={item.done ? "text-[13.5px] text-text-secondary" : "text-[13.5px] font-medium text-text-primary"}>
                {item.label}
              </span>
            </span>
            {!item.done &&
              (onGo ? (
                <button
                  type="button"
                  onClick={() => onGo(item.section)}
                  className="shrink-0 text-[13px] font-medium text-text-accent hover:underline"
                >
                  {item.action}
                </button>
              ) : (
                <Link
                  to={`/app/patients/${patientId}?complete=1${facilityId ? `&clinic=${facilityId}` : ""}#${item.section}`}
                  className="shrink-0 text-[13px] font-medium text-text-accent hover:underline"
                >
                  {item.action}
                </Link>
              ))}
          </li>
        ))}
      </ul>
    </div>
  );
}
