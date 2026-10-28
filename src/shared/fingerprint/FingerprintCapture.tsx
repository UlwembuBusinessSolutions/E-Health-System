import { useCallback, useEffect, useRef, useState, type ReactNode } from "react";
import clsx from "clsx";
import {
  AlertTriangle,
  Ban,
  CheckCircle2,
  Fingerprint,
  Loader2,
  RefreshCw,
  ScanLine,
  ShieldAlert,
  Undo2,
  X,
} from "lucide-react";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import {
  applyCapture,
  canAcceptPoor,
  isPoor,
  type CapturedFingerDraft,
  type FingerDraft,
  type FingerprintDraft,
  type MissingFingerDraft,
} from "./draft";
import {
  fingerLabel,
  fingerShortLabel,
  LEFT_HAND,
  MISSING_LABELS,
  PLACEMENTS,
  QUALITY_LABELS,
  qualityBand,
  RIGHT_HAND,
  type FingerPosition,
  type MissingType,
  type Placement,
} from "./fingers";
import {
  captureFromAgent,
  checkAgent,
  ScanError,
  type AgentStatus,
  type CaptureProgress,
  type CaptureRequest,
} from "./scannerAgent";

interface FingerprintCaptureProps {
  value: FingerprintDraft;
  onChange: (draft: FingerprintDraft) => void;
  subjectKind: "patient" | "staff";
  disabled?: boolean;
}

interface ActiveCapture {
  title: string;
  instruction: string;
  cancel: () => void;
}

// 4-4-2 capture with review: right four, left four, both thumbs, each split
// into single fingers by the scanner, scored, and shown on a ten-finger grid
// where any finger can be recaptured on its own or marked missing. Holds
// nothing itself beyond the in-progress scan; the draft belongs to the caller,
// the same way PhotoCapture hands its File back up.
export function FingerprintCapture({ value, onChange, subjectKind, disabled }: FingerprintCaptureProps) {
  const [agent, setAgent] = useState<AgentStatus>({ state: "checking" });
  const [active, setActive] = useState<ActiveCapture | null>(null);
  const [progress, setProgress] = useState<CaptureProgress>({});
  const [captureError, setCaptureError] = useState<ScanError | null>(null);
  const [enlarged, setEnlarged] = useState<CapturedFingerDraft | null>(null);
  const [markingMissing, setMarkingMissing] = useState<FingerPosition | null>(null);

  // A capture finishes asynchronously; folding it into a stale `value` would
  // drop anything changed meanwhile (a reason typed, a finger marked missing).
  const latest = useRef(value);
  latest.current = value;
  const activeRef = useRef<ActiveCapture | null>(null);
  activeRef.current = active;

  const refreshAgent = useCallback(async () => {
    setAgent({ state: "checking" });
    setAgent(await checkAgent());
  }, []);

  useEffect(() => {
    void refreshAgent();
    // Leaving the page mid-capture stops the scanner too.
    return () => activeRef.current?.cancel();
  }, [refreshAgent]);

  const ready = agent.state === "ready" && !disabled;

  const run = (request: CaptureRequest, title: string, instruction: string) => {
    if (active) return;
    setCaptureError(null);
    setProgress({});
    const { result, cancel } = captureFromAgent(request, (update) => setProgress((p) => ({ ...p, ...update })));
    setActive({ title, instruction, cancel });
    result
      .then((captured) => onChange(applyCapture(latest.current, captured)))
      .catch((error: unknown) => {
        const scanError =
          error instanceof ScanError ? error : new ScanError("SDK_ERROR", "Something went wrong with the scanner.");
        if (scanError.code !== "CANCELLED") setCaptureError(scanError);
        if (scanError.code === "AGENT_UNREACHABLE" || scanError.code === "NO_DEVICE") void refreshAgent();
      })
      .finally(() => {
        setActive(null);
        setProgress({});
      });
  };

  const capturePlacement = (placement: Placement) => {
    const skip = placement.fingers.filter((f) => value.fingers[f]?.kind === "missing");
    run({ mode: placement.mode, skip }, placement.title, placement.instruction);
  };

  const captureSingle = (position: FingerPosition) => {
    run(
      { mode: "SINGLE", finger: position },
      fingerLabel(position),
      `Place the ${fingerLabel(position).toLowerCase()} flat on the scanner.`,
    );
  };

  const setFinger = (position: FingerPosition, finger: FingerDraft | undefined) => {
    const fingers = { ...latest.current.fingers };
    if (finger) fingers[position] = finger;
    else delete fingers[position];
    onChange({ ...latest.current, fingers });
  };

  const capturedCount = Object.values(value.fingers).filter((f) => f?.kind === "captured").length;

  return (
    <div className="flex flex-col gap-4">
      <ScannerStatus agent={agent} onRefresh={refreshAgent} busy={!!active} />

      <ConsentBlock value={value} onChange={onChange} subjectKind={subjectKind} disabled={disabled} />

      <div className="grid gap-2 sm:grid-cols-3">
        {PLACEMENTS.map((placement, index) => (
          <PlacementButton
            key={placement.mode}
            step={index + 1}
            placement={placement}
            draft={value}
            disabled={!ready || !!active}
            onCapture={() => capturePlacement(placement)}
          />
        ))}
      </div>

      {active && <LiveCapture active={active} progress={progress} />}

      {captureError && (
        <div
          role="alert"
          className="flex items-start gap-2.5 rounded-lg border border-danger-500/30 bg-danger-50 px-3.5 py-2.5 text-[13.5px] text-danger-600"
        >
          <AlertTriangle className="mt-0.5 size-4 shrink-0" aria-hidden />
          <span>
            {captureError.message}
            {captureError.code === "WRONG_FINGER_COUNT" &&
              " If a finger is missing or injured, mark it missing on the grid below first, then capture again."}
          </span>
        </div>
      )}

      <div className="grid gap-4 sm:grid-cols-2">
        {[
          { title: "Right hand", fingers: RIGHT_HAND },
          { title: "Left hand", fingers: LEFT_HAND },
        ].map((hand) => (
          <div key={hand.title}>
            <p className="mb-2 text-[12.5px] font-semibold uppercase tracking-wide text-text-secondary">{hand.title}</p>
            <div className="grid grid-cols-5 gap-1.5">
              {hand.fingers.map((position) => (
                <FingerTile
                  key={position}
                  position={position}
                  finger={value.fingers[position]}
                  canCapture={ready && !active}
                  disabled={disabled || !!active}
                  onEnlarge={setEnlarged}
                  onRecapture={() => captureSingle(position)}
                  onMarkMissing={() => setMarkingMissing(position)}
                  onClear={() => setFinger(position, undefined)}
                />
              ))}
            </div>
          </div>
        ))}
      </div>

      {markingMissing && (
        <MissingForm
          position={markingMissing}
          onCancel={() => setMarkingMissing(null)}
          onSave={(finger) => {
            setFinger(finger.position, finger);
            setMarkingMissing(null);
          }}
        />
      )}

      <PoorFingerReasons draft={value} onChange={(f) => setFinger(f.position, f)} disabled={disabled} />

      <p className="text-[12.5px] text-text-secondary">
        {capturedCount} of 10 fingers captured. Fingers are stored encrypted and can only be viewed by staff who capture
        fingerprints.
      </p>

      {enlarged && <Enlarged finger={enlarged} onClose={() => setEnlarged(null)} />}
    </div>
  );
}

// ---- Scanner status ----------------------------------------------------------

function ScannerStatus({ agent, onRefresh, busy }: { agent: AgentStatus; onRefresh: () => void; busy: boolean }) {
  const content = (() => {
    switch (agent.state) {
      case "checking":
        return { tone: "neutral", icon: <Loader2 className="size-4 animate-spin" aria-hidden />, text: "Looking for the fingerprint scanner…" };
      case "unreachable":
        return {
          tone: "warning",
          icon: <AlertTriangle className="size-4" aria-hidden />,
          text: "The scanner program isn't running on this PC. Start the Ulwembu Scanner Agent, then check again.",
        };
      case "no-device":
        return {
          tone: "warning",
          icon: <AlertTriangle className="size-4" aria-hidden />,
          text: agent.health.problem ?? "No fingerprint scanner is plugged into this PC.",
        };
      case "ready":
        return {
          tone: "success",
          icon: <CheckCircle2 className="size-4" aria-hidden />,
          text: `Scanner ready: ${agent.health.deviceModel} at ${agent.health.stationId}.`,
        };
    }
  })();

  return (
    <div
      role="status"
      className={clsx(
        "flex items-start justify-between gap-3 rounded-lg border px-3.5 py-2.5 text-[13px]",
        content.tone === "success" && "border-success-500/30 bg-success-50 text-success-600",
        content.tone === "warning" && "border-amber-500/30 bg-amber-50 text-amber-600",
        content.tone === "neutral" && "border-border-subtle bg-surface-sunken text-text-secondary",
      )}
    >
      <span className="flex items-start gap-2">
        <span className="mt-0.5 shrink-0">{content.icon}</span>
        {content.text}
      </span>
      {agent.state !== "checking" && !busy && (
        <button
          type="button"
          onClick={onRefresh}
          className="inline-flex shrink-0 items-center gap-1 font-medium underline-offset-2 hover:underline"
        >
          <RefreshCw className="size-3.5" aria-hidden />
          Check again
        </button>
      )}
    </div>
  );
}

// ---- Consent -----------------------------------------------------------------

function ConsentBlock({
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
  const who = subjectKind === "patient" ? "patient" : "staff member";
  return (
    <div className="flex flex-col gap-3 rounded-lg border border-border-subtle bg-surface-sunken p-3.5">
      <label className="flex items-start gap-2.5 text-[13.5px] text-text-primary">
        <input
          type="checkbox"
          className="mt-0.5 size-4 accent-brand-500"
          checked={value.consentGiven}
          disabled={disabled}
          onChange={(e) => onChange({ ...value, consentGiven: e.target.checked })}
        />
        <span>
          Consent was given for this {who}'s fingerprints to be captured and stored to confirm their identity.
        </span>
      </label>
      {subjectKind === "patient" && (
        <fieldset className="flex flex-wrap items-center gap-x-4 gap-y-1.5 pl-6 text-[13px] text-text-secondary">
          <legend className="sr-only">Consent given by</legend>
          <span>Given by:</span>
          {(
            [
              ["SUBJECT", "The patient"],
              ["GUARDIAN", "A parent or guardian"],
            ] as const
          ).map(([option, label]) => (
            <label key={option} className="flex items-center gap-1.5 text-text-primary">
              <input
                type="radio"
                name="fingerprint-consent-by"
                className="accent-brand-500"
                checked={value.consentGivenBy === option}
                disabled={disabled}
                onChange={() => onChange({ ...value, consentGivenBy: option })}
              />
              {label}
            </label>
          ))}
        </fieldset>
      )}
    </div>
  );
}

// ---- Placements --------------------------------------------------------------

function PlacementButton({
  step,
  placement,
  draft,
  disabled,
  onCapture,
}: {
  step: number;
  placement: Placement;
  draft: FingerprintDraft;
  disabled: boolean;
  onCapture: () => void;
}) {
  const fingers = placement.fingers.map((p) => draft.fingers[p]);
  const allMissing = fingers.every((f) => f?.kind === "missing");
  const captured = fingers.filter((f): f is CapturedFingerDraft => f?.kind === "captured");
  const needsWork = captured.some((f) => f.liveness === "FAKE" || isPoor(f));
  const expected = fingers.filter((f) => f?.kind !== "missing").length;
  const done = captured.length > 0;

  return (
    <div
      className={clsx(
        "flex flex-col gap-2 rounded-lg border p-3",
        needsWork ? "border-danger-500/40 bg-danger-50/40" : done ? "border-success-500/40 bg-success-50/40" : "border-border-subtle",
      )}
    >
      <div className="flex items-center gap-2">
        <span className="flex size-6 items-center justify-center rounded-full bg-surface-sunken text-[12px] font-semibold text-text-secondary">
          {step}
        </span>
        <span className="text-[13.5px] font-semibold text-text-primary">{placement.title}</span>
      </div>
      <p className="text-[12.5px] text-text-secondary">
        {allMissing
          ? "All marked missing."
          : done
            ? `${captured.length} of ${expected} captured${needsWork ? ", needs attention" : ""}.`
            : `${expected} finger${expected === 1 ? "" : "s"} at once.`}
      </p>
      <Button
        type="button"
        variant={done ? "secondary" : "primary"}
        disabled={disabled || allMissing}
        icon={<ScanLine className="size-4" aria-hidden />}
        onClick={onCapture}
      >
        {done ? "Recapture" : "Capture"}
      </Button>
    </div>
  );
}

const PLACEMENT_QUALITY_CLASSES: Record<string, string> = {
  GOOD: "bg-success-500",
  FAIR: "bg-amber-500",
  POOR: "bg-danger-500",
};

function LiveCapture({ active, progress }: { active: ActiveCapture; progress: CaptureProgress }) {
  const status =
    progress.state === "PROCESSING"
      ? "Hold still, processing…"
      : progress.fingerCount === "TOO_FEW_FINGERS"
        ? "Not all fingers are on the glass yet."
        : progress.fingerCount === "TOO_MANY_FINGERS"
          ? "Too many fingers on the glass."
          : progress.state === "FINGERS_DETECTED"
            ? "Fingers detected, keep them still and press evenly."
            : "Waiting for fingers…";

  return (
    <div className="flex flex-col items-center gap-3 rounded-lg border border-brand-400/40 bg-brand-50/40 p-4 sm:flex-row sm:items-start">
      <div className="flex h-40 w-full max-w-[260px] shrink-0 items-center justify-center overflow-hidden rounded-lg border border-border-strong bg-white">
        {progress.preview ? (
          <img src={`data:image/png;base64,${progress.preview}`} alt="Live scanner view" className="max-h-full max-w-full object-contain" />
        ) : (
          <Fingerprint className="size-10 animate-pulse text-text-secondary" aria-hidden />
        )}
      </div>
      <div className="flex flex-1 flex-col gap-2 text-center sm:text-left">
        <p className="text-[14px] font-semibold text-text-primary">Capturing: {active.title}</p>
        <p className="text-[13.5px] text-text-primary">{active.instruction}</p>
        <p className="flex items-center justify-center gap-1.5 text-[13px] text-text-secondary sm:justify-start" aria-live="polite">
          <Loader2 className="size-3.5 animate-spin" aria-hidden />
          {status}
        </p>
        {progress.placementQualities && progress.placementQualities.length > 0 && (
          <div className="flex justify-center gap-1.5 sm:justify-start" aria-hidden>
            {progress.placementQualities.map((quality, i) => (
              <span key={i} className={clsx("h-1.5 w-8 rounded-full", PLACEMENT_QUALITY_CLASSES[quality] ?? "bg-ink-100")} />
            ))}
          </div>
        )}
        <div>
          <Button type="button" variant="secondary" onClick={active.cancel}>
            Cancel
          </Button>
        </div>
      </div>
    </div>
  );
}

// ---- Finger grid -------------------------------------------------------------

const BAND_CLASSES = {
  good: "bg-success-50 text-success-600",
  fair: "bg-amber-50 text-amber-600",
  poor: "bg-danger-50 text-danger-600",
} as const;

function FingerTile({
  position,
  finger,
  canCapture,
  disabled,
  onEnlarge,
  onRecapture,
  onMarkMissing,
  onClear,
}: {
  position: FingerPosition;
  finger: FingerDraft | undefined;
  canCapture: boolean;
  disabled?: boolean;
  onEnlarge: (finger: CapturedFingerDraft) => void;
  onRecapture: () => void;
  onMarkMissing: () => void;
  onClear: () => void;
}) {
  const label = fingerLabel(position);
  const fake = finger?.kind === "captured" && finger.liveness === "FAKE";
  const band = finger?.kind === "captured" ? qualityBand(finger.nfiq2) : null;
  const flagged = fake || band === "poor";

  return (
    <div
      className={clsx(
        "flex min-w-0 flex-col gap-1 rounded-lg border p-1",
        flagged ? "border-danger-500/60" : finger?.kind === "captured" ? "border-success-500/40" : "border-border-subtle",
      )}
    >
      {finger?.kind === "captured" ? (
        <button
          type="button"
          onClick={() => onEnlarge(finger)}
          className="flex aspect-[3/4] items-center justify-center overflow-hidden rounded-md bg-white"
          aria-label={`Enlarge ${label}`}
        >
          <img src={`data:image/png;base64,${finger.image}`} alt="" className="max-h-full max-w-full object-contain" />
        </button>
      ) : finger?.kind === "missing" ? (
        <div className="flex aspect-[3/4] flex-col items-center justify-center gap-1 rounded-md bg-surface-sunken px-1 text-center text-text-secondary">
          <Ban className="size-4" aria-hidden />
          <span className="text-[10.5px] leading-tight">{MISSING_LABELS[finger.type]}</span>
        </div>
      ) : (
        <div className="flex aspect-[3/4] items-center justify-center rounded-md border border-dashed border-border-strong bg-surface-sunken text-text-secondary">
          <Fingerprint className="size-5 opacity-50" aria-hidden />
        </div>
      )}

      <p className="truncate text-center text-[11.5px] font-medium text-text-primary" title={label}>
        {fingerShortLabel(position)}
      </p>

      {finger?.kind === "captured" && (
        <span
          className={clsx(
            "mx-auto rounded-full px-1.5 py-0.5 text-[10.5px] font-semibold",
            fake ? "bg-danger-50 text-danger-600" : BAND_CLASSES[band!],
          )}
          title={`NFIQ 2 score ${finger.nfiq2} of 100`}
        >
          {fake ? "Fake" : `${QUALITY_LABELS[band!]} ${finger.nfiq2}`}
        </span>
      )}

      <div className="flex justify-center gap-0.5">
        {finger?.kind !== "missing" && (
          <TileAction
            label={finger ? `Recapture ${label}` : `Capture ${label}`}
            disabled={!canCapture}
            onClick={onRecapture}
            emphasis={flagged}
          >
            <ScanLine className="size-3.5" aria-hidden />
          </TileAction>
        )}
        {!finger && (
          <TileAction label={`Mark ${label} missing`} disabled={disabled} onClick={onMarkMissing}>
            <Ban className="size-3.5" aria-hidden />
          </TileAction>
        )}
        {finger && (
          <TileAction label={finger.kind === "missing" ? `Undo ${label} missing` : `Remove ${label}`} disabled={disabled} onClick={onClear}>
            {finger.kind === "missing" ? <Undo2 className="size-3.5" aria-hidden /> : <X className="size-3.5" aria-hidden />}
          </TileAction>
        )}
      </div>
    </div>
  );
}

function TileAction({
  label,
  disabled,
  emphasis,
  onClick,
  children,
}: {
  label: string;
  disabled?: boolean;
  emphasis?: boolean;
  onClick: () => void;
  children: ReactNode;
}) {
  return (
    <button
      type="button"
      aria-label={label}
      title={label}
      disabled={disabled}
      onClick={onClick}
      className={clsx(
        "flex size-7 items-center justify-center rounded-md transition-colors duration-150 disabled:cursor-not-allowed disabled:opacity-40",
        emphasis ? "bg-danger-50 text-danger-600 hover:bg-danger-500 hover:text-white" : "text-text-secondary hover:bg-surface-sunken hover:text-text-primary",
      )}
    >
      {children}
    </button>
  );
}

function MissingForm({
  position,
  onCancel,
  onSave,
}: {
  position: FingerPosition;
  onCancel: () => void;
  onSave: (finger: MissingFingerDraft) => void;
}) {
  const [type, setType] = useState<MissingType>("AMPUTATED");
  const [note, setNote] = useState("");
  const noteRequired = type === "UNABLE_TO_CAPTURE";

  return (
    <div className="flex flex-col gap-3 rounded-lg border border-border-strong bg-surface-raised p-3.5">
      <p className="text-[13.5px] font-semibold text-text-primary">Mark {fingerLabel(position).toLowerCase()} as missing</p>
      <Select
        label="Reason"
        value={type}
        onChange={(e) => setType(e.target.value as MissingType)}
        options={(Object.keys(MISSING_LABELS) as MissingType[]).map((t) => ({ value: t, label: MISSING_LABELS[t] }))}
      />
      <Input
        label={noteRequired ? "Note" : "Note (optional)"}
        required={noteRequired}
        maxLength={300}
        value={note}
        onChange={(e) => setNote(e.target.value)}
        placeholder={noteRequired ? "Why couldn't it be captured?" : "e.g. bandaged after a cut"}
      />
      <div className="flex gap-2">
        <Button
          type="button"
          disabled={noteRequired && !note.trim()}
          onClick={() => onSave({ kind: "missing", position, type, note })}
        >
          Mark missing
        </Button>
        <Button type="button" variant="secondary" onClick={onCancel}>
          Cancel
        </Button>
      </div>
    </div>
  );
}

// Poor fingers: recapture is the answer, until a finger has been tried enough
// times that keeping the best attempt with a reason is fairer than retrying.
function PoorFingerReasons({
  draft,
  onChange,
  disabled,
}: {
  draft: FingerprintDraft;
  onChange: (finger: CapturedFingerDraft) => void;
  disabled?: boolean;
}) {
  const poor = Object.values(draft.fingers).filter((f): f is CapturedFingerDraft => !!f && isPoor(f) && f.liveness !== "FAKE");
  if (poor.length === 0) return null;

  return (
    <div className="flex flex-col gap-3 rounded-lg border border-danger-500/30 bg-danger-50/50 p-3.5">
      <p className="flex items-center gap-1.5 text-[13.5px] font-semibold text-danger-600">
        <ShieldAlert className="size-4" aria-hidden />
        Poor quality: recapture these fingers
      </p>
      {poor.map((finger) =>
        canAcceptPoor(finger) ? (
          <Input
            key={finger.position}
            label={`Reason for keeping ${fingerLabel(finger.position).toLowerCase()} (tried ${finger.attempts} times)`}
            maxLength={300}
            disabled={disabled}
            value={finger.lowQualityReason}
            onChange={(e) => onChange({ ...finger, lowQualityReason: e.target.value })}
            placeholder="e.g. worn or scarred fingertip"
          />
        ) : (
          <p key={finger.position} className="text-[13px] text-danger-600">
            {fingerLabel(finger.position)} scored {finger.nfiq2}. Clean the glass, press a little firmer and recapture it
            ({finger.attempts} of 3 tries before it can be kept as is).
          </p>
        ),
      )}
    </div>
  );
}

function Enlarged({ finger, onClose }: { finger: CapturedFingerDraft; onClose: () => void }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const band = qualityBand(finger.nfiq2);
  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label={fingerLabel(finger.position)}
      className="fixed inset-0 z-50 flex items-center justify-center bg-ink-900/45 p-3 sm:p-6"
      onClick={onClose}
    >
      <div className="flex max-h-full flex-col gap-3 rounded-2xl bg-surface-raised p-4 shadow-card" onClick={(e) => e.stopPropagation()}>
        <div className="flex items-center justify-between gap-6">
          <p className="text-[14.5px] font-semibold text-text-primary">{fingerLabel(finger.position)}</p>
          <button type="button" onClick={onClose} aria-label="Close" className="rounded-md p-1 text-text-secondary hover:bg-surface-sunken">
            <X className="size-4" aria-hidden />
          </button>
        </div>
        <img
          src={`data:image/png;base64,${finger.image}`}
          alt={`${fingerLabel(finger.position)} fingerprint`}
          className="max-h-[70vh] w-auto rounded-md bg-white object-contain"
        />
        <p className="text-[12.5px] text-text-secondary">
          {QUALITY_LABELS[band]} quality, NFIQ 2 score {finger.nfiq2} of 100 · {finger.width}×{finger.height} px at{" "}
          {finger.dpi} dpi · attempt {finger.attempts}
        </p>
      </div>
    </div>
  );
}
