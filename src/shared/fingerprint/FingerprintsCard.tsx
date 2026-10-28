import { useEffect, useState } from "react";
import clsx from "clsx";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Ban, CheckCircle2, Fingerprint, Lock, ScanLine } from "lucide-react";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { ApiError } from "@/shared/api/client";
import {
  fetchFingerprintImage,
  getFingerprints,
  saveFingerprints,
  type FingerOnFile,
  type FingerprintSubject,
} from "@/shared/api/fingerprints";
import { FingerprintCapture } from "./FingerprintCapture";
import { draftHasFingers, draftProblem, EMPTY_DRAFT, toSavePayload, type FingerprintDraft } from "./draft";
import { fingerShortLabel, LEFT_HAND, MISSING_LABELS, QUALITY_LABELS, qualityBand, RIGHT_HAND } from "./fingers";

// A person's fingerprints on file, on their patient record or staff profile,
// with "Recapture" opening the same capture screen registration uses. Saving
// sends only the fingers touched in that sitting; every other finger keeps
// what's already on file (FingerprintService's newest-session-wins rule).
export function FingerprintsCard({
  subject,
  archived = false,
  className = "mt-6 p-6",
}: {
  subject: FingerprintSubject;
  archived?: boolean;
  className?: string;
}) {
  const queryClient = useQueryClient();
  const queryKey = ["fingerprints", subject.kind, subject.id];
  const [capturing, setCapturing] = useState(false);
  const [draft, setDraft] = useState<FingerprintDraft>(EMPTY_DRAFT);
  const [justSaved, setJustSaved] = useState(false);

  const record = useQuery({ queryKey, queryFn: () => getFingerprints(subject) });

  const save = useMutation({
    mutationFn: () => saveFingerprints(subject, toSavePayload(draft)),
    onSuccess: (saved) => {
      queryClient.setQueryData(queryKey, saved);
      setCapturing(false);
      setDraft(EMPTY_DRAFT);
      setJustSaved(true);
    },
  });

  const fingers = record.data?.fingers ?? [];
  const onFile = fingers.filter((f) => f.status === "CAPTURED").length;
  const problem = draftProblem(draft);
  const latest = fingers
    .filter((f) => f.capturedAt)
    .sort((a, b) => (b.capturedAt ?? "").localeCompare(a.capturedAt ?? ""))[0];

  return (
    <Card className={className}>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="flex items-center gap-2 text-[14.5px] font-semibold text-text-primary">
            <Fingerprint className="size-4 text-text-secondary" aria-hidden />
            Fingerprints
          </h2>
          <p className="mt-0.5 text-[12.5px] text-text-secondary">
            {record.isLoading
              ? "Loading…"
              : onFile === 0 && !latest
                ? "None on file yet."
                : `${onFile} of 10 fingers on file${
                    latest
                      ? ` · last captured ${formatDate(latest.capturedAt!)}${latest.capturedByName ? ` by ${latest.capturedByName}` : ""}`
                      : ""
                  }.`}
          </p>
        </div>
        {!capturing && !archived && record.isSuccess && (
          <Button
            type="button"
            variant="secondary"
            icon={<ScanLine className="size-4" aria-hidden />}
            onClick={() => {
              setJustSaved(false);
              save.reset();
              setCapturing(true);
            }}
          >
            {onFile > 0 ? "Recapture" : "Capture fingerprints"}
          </Button>
        )}
      </div>

      {record.isError && (
        <p role="alert" className="mt-3 text-[13.5px] text-danger-600">
          Fingerprints couldn't be loaded.
        </p>
      )}

      {justSaved && (
        <p className="mt-3 flex items-center gap-1.5 text-[13px] text-success-600">
          <CheckCircle2 className="size-3.5" aria-hidden />
          Fingerprints saved.
        </p>
      )}

      {capturing ? (
        <div className="mt-4 flex flex-col gap-4">
          <FingerprintCapture
            value={draft}
            onChange={setDraft}
            subjectKind={subject.kind}
            disabled={save.isPending}
          />
          {save.isError && (
            <p role="alert" className="text-[13.5px] text-danger-600">
              {save.error instanceof ApiError ? save.error.message : "Couldn't save the fingerprints. Try again."}
            </p>
          )}
          {problem && draftHasFingers(draft) && <p className="text-[13px] text-amber-600">{problem}</p>}
          <div className="flex gap-2">
            <Button
              type="button"
              loading={save.isPending}
              disabled={!draftHasFingers(draft) || !!problem}
              onClick={() => save.mutate()}
            >
              Save fingerprints
            </Button>
            <Button
              type="button"
              variant="secondary"
              disabled={save.isPending}
              onClick={() => {
                setCapturing(false);
                setDraft(EMPTY_DRAFT);
              }}
            >
              Cancel
            </Button>
          </div>
        </div>
      ) : (
        record.isSuccess &&
        (onFile > 0 || latest) && (
          <div className="mt-4 grid gap-4 sm:grid-cols-2">
            {[
              { title: "Right hand", positions: RIGHT_HAND },
              { title: "Left hand", positions: LEFT_HAND },
            ].map((hand) => (
              <div key={hand.title}>
                <p className="mb-2 text-[12.5px] font-semibold uppercase tracking-wide text-text-secondary">
                  {hand.title}
                </p>
                <div className="grid grid-cols-5 gap-1.5">
                  {hand.positions.map((position) => (
                    <FingerOnFileTile
                      key={position}
                      subject={subject}
                      finger={fingers.find((f) => f.position === position)!}
                    />
                  ))}
                </div>
              </div>
            ))}
          </div>
        )
      )}
    </Card>
  );
}

const BAND_CLASSES = {
  good: "bg-success-50 text-success-600",
  fair: "bg-amber-50 text-amber-600",
  poor: "bg-danger-50 text-danger-600",
} as const;

function FingerOnFileTile({ subject, finger }: { subject: FingerprintSubject; finger: FingerOnFile }) {
  const image = useFingerprintImage(subject, finger.imageId);
  const band = finger.nfiq2 != null ? qualityBand(finger.nfiq2) : null;
  const tooltip =
    finger.status === "CAPTURED"
      ? `NFIQ 2 score ${finger.nfiq2}${finger.lowQualityReason ? ` · kept because: ${finger.lowQualityReason}` : ""}`
      : finger.status === "MISSING"
        ? `${MISSING_LABELS[finger.missingType!]}${finger.note ? `: ${finger.note}` : ""}`
        : "Not captured";

  return (
    <div className="flex min-w-0 flex-col gap-1 rounded-lg border border-border-subtle p-1" title={tooltip}>
      <div className="flex aspect-[3/4] items-center justify-center overflow-hidden rounded-md bg-surface-sunken text-text-secondary">
        {finger.status === "CAPTURED" ? (
          image.state === "loaded" ? (
            <img src={image.url} alt="" className="size-full bg-white object-contain" />
          ) : image.state === "forbidden" ? (
            <Lock className="size-4" aria-label="Image restricted" />
          ) : (
            <Fingerprint className="size-5 animate-pulse opacity-50" aria-hidden />
          )
        ) : finger.status === "MISSING" ? (
          <Ban className="size-4" aria-hidden />
        ) : (
          <Fingerprint className="size-5 opacity-30" aria-hidden />
        )}
      </div>
      <p className="truncate text-center text-[11.5px] font-medium text-text-primary">
        {fingerShortLabel(finger.position)}
      </p>
      <span
        className={clsx(
          "mx-auto rounded-full px-1.5 py-0.5 text-[10.5px] font-semibold",
          band ? BAND_CLASSES[band] : "bg-ink-100 text-ink-600",
        )}
      >
        {band ? `${QUALITY_LABELS[band]} ${finger.nfiq2}` : finger.status === "MISSING" ? "Missing" : "—"}
      </span>
    </div>
  );
}

type ImageState = { state: "none" | "loading" | "forbidden" | "failed" } | { state: "loaded"; url: string };

// Each thumbnail is fetched with the session headers into a local object URL,
// revoked when the tile unmounts. A 403 means this user can see which fingers
// are on file but not the prints themselves (FingerprintService.patientImage()).
function useFingerprintImage(subject: FingerprintSubject, imageId: string | null): ImageState {
  const [image, setImage] = useState<ImageState>({ state: imageId ? "loading" : "none" });

  useEffect(() => {
    if (!imageId) {
      setImage({ state: "none" });
      return;
    }
    let url: string | null = null;
    let cancelled = false;
    setImage({ state: "loading" });
    fetchFingerprintImage(subject, imageId)
      .then((objectUrl) => {
        url = objectUrl;
        if (cancelled) URL.revokeObjectURL(objectUrl);
        else setImage({ state: "loaded", url: objectUrl });
      })
      .catch((error: unknown) => {
        if (!cancelled) setImage({ state: error instanceof ApiError && error.status === 403 ? "forbidden" : "failed" });
      });
    return () => {
      cancelled = true;
      if (url) URL.revokeObjectURL(url);
    };
    // subject.kind/id rather than the object, so a re-render doesn't refetch.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [subject.kind, subject.id, imageId]);

  return image;
}

function formatDate(iso: string): string {
  return new Date(iso).toLocaleString("en-ZA", { dateStyle: "medium", timeStyle: "short" });
}
