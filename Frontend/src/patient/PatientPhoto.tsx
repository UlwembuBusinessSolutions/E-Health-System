import { useQuery } from "@tanstack/react-query";
import clsx from "clsx";
import { getPatientDocumentDownloadUrl, listPatientDocuments } from "@/shared/api/patients";

export const patientDocumentsKey = (patientId: string) => ["patients", patientId, "documents"] as const;

// The patient's current photo (their newest PATIENT_PHOTO document, in object
// storage), or their initials when there is none.
export function PatientPhoto({
  patientId,
  initials,
  className,
}: {
  patientId: string;
  initials: string;
  className?: string;
}) {
  const documents = useQuery({ queryKey: patientDocumentsKey(patientId), queryFn: () => listPatientDocuments(patientId) });
  const photo = (documents.data ?? [])
    .filter((d) => d.documentType === "PATIENT_PHOTO")
    .sort((a, b) => b.uploadedAt.localeCompare(a.uploadedAt))[0];
  const url = useQuery({
    queryKey: ["patients", patientId, "photo-url", photo?.id],
    queryFn: () => getPatientDocumentDownloadUrl(patientId, photo?.id as string),
    enabled: !!photo,
    // The download URL is short-lived; fetch a fresh one rather than reuse an expired one.
    staleTime: 60_000,
  });
  return (
    <span
      className={clsx(
        "flex size-16 shrink-0 items-center justify-center overflow-hidden rounded-2xl bg-brand-50 text-[20px] font-semibold text-brand-700",
        className,
      )}
    >
      {url.data ? <img src={url.data} alt="Patient" className="size-full object-cover" /> : initials.toUpperCase()}
    </span>
  );
}
