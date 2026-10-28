import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { AlertCircle, CheckCircle2, Fingerprint, Loader2 } from "lucide-react";
import { Button } from "@/shared/components/Button";
import { ApiError } from "@/shared/api/client";
import { saveFingerprints, type FingerprintSubject } from "@/shared/api/fingerprints";
import { FingerprintCapture } from "./FingerprintCapture";
import { draftHasFingers, EMPTY_DRAFT, toSavePayload, type FingerprintDraft } from "./draft";

// The optional "Fingerprints" block on the register-patient and add-staff
// forms. Collapsed until someone chooses to capture, so a desk without a
// scanner sees one line rather than a ten-finger grid. Like the photo, the
// captured draft is only sent once the record exists (useFingerprintFollowUp).
export function FingerprintSection({
  value,
  onChange,
  subjectKind,
  disabled,
}: {
  value: FingerprintDraft;
  onChange: (draft: FingerprintDraft) => void;
  subjectKind: "patient" | "staff";
  disabled?: boolean;
}) {
  const [open, setOpen] = useState(draftHasFingers(value));
  const record = subjectKind === "patient" ? "record" : "account";

  return (
    <div className="flex flex-col gap-3 rounded-lg border border-border-subtle bg-surface-sunken p-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <p className="flex items-center gap-1.5 text-[13px] font-semibold text-text-secondary">
            <Fingerprint className="size-4" aria-hidden />
            Fingerprints (optional)
          </p>
          <p className="mt-0.5 max-w-md text-[12.5px] text-text-secondary">
            Saved automatically once the {record} is created. Can also be captured later from the{" "}
            {subjectKind === "patient" ? "patient's record" : "staff member's profile"}.
          </p>
        </div>
        {open ? (
          <Button
            type="button"
            variant="ghost"
            disabled={disabled}
            onClick={() => {
              onChange(EMPTY_DRAFT);
              setOpen(false);
            }}
          >
            Discard
          </Button>
        ) : (
          <Button type="button" variant="secondary" disabled={disabled} onClick={() => setOpen(true)}>
            Capture fingerprints
          </Button>
        )}
      </div>
      {open && (
        <div className="rounded-lg bg-surface-raised p-3.5">
          <FingerprintCapture value={value} onChange={onChange} subjectKind={subjectKind} disabled={disabled} />
        </div>
      )}
    </div>
  );
}

// Sends a create form's fingerprint draft once the new record's id is known.
// Best-effort, like the photo and documents: the record already exists, so a
// failure here is reported on the success screen, not as "creation failed".
export function useFingerprintFollowUp() {
  const mutation = useMutation({
    mutationFn: ({ subject, draft }: { subject: FingerprintSubject; draft: FingerprintDraft }) =>
      saveFingerprints(subject, toSavePayload(draft)),
  });
  return {
    saveFor: (subject: FingerprintSubject, draft: FingerprintDraft) => {
      if (draftHasFingers(draft)) mutation.mutate({ subject, draft });
    },
    mutation,
  };
}

export function FingerprintSaveStatus({
  mutation,
  retryFrom,
}: {
  mutation: ReturnType<typeof useFingerprintFollowUp>["mutation"];
  retryFrom: string;
}) {
  if (mutation.isPending) {
    return (
      <p className="flex items-center gap-1.5 text-[13px] text-text-secondary">
        <Loader2 className="size-3.5 animate-spin" aria-hidden />
        Saving fingerprints…
      </p>
    );
  }
  if (mutation.isSuccess) {
    const count = mutation.data.fingers.filter((f) => f.status === "CAPTURED").length;
    return (
      <p className="flex items-center gap-1.5 text-[13px] text-success-600">
        <CheckCircle2 className="size-3.5" aria-hidden />
        Fingerprints saved ({count} of 10 fingers).
      </p>
    );
  }
  if (mutation.isError) {
    return (
      <p className="flex items-center gap-1.5 text-[13px] text-danger-600">
        <AlertCircle className="size-3.5 shrink-0" aria-hidden />
        {mutation.error instanceof ApiError ? mutation.error.message : "Couldn't save the fingerprints."} You can
        capture them again from {retryFrom}.
      </p>
    );
  }
  return null;
}
