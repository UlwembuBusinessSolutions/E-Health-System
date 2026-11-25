import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { Check, Plus, Trash2 } from "lucide-react";
import { ApiError } from "@/shared/api/client";
import { consultationFormsKey, setClassifications, visitCareKey, type VisitClassification } from "@/shared/api/patientCare";
import { Button } from "@/shared/components/Button";
import { Select } from "@/shared/components/Select";
import { useServiceStreams } from "@/shared/lib/useServiceStreams";
import { Modal } from "@/pharmacy/components/Modal";

interface Row {
  key: number;
  streamCode: string;
  reasons: string[];
}

// The visit's classifications grouped back into one row per stream.
function rowsFrom(classifications: VisitClassification[]): Row[] {
  const byStream = new Map<string, string[]>();
  for (const c of classifications) {
    const reasons = byStream.get(c.streamCode) ?? [];
    if (c.subStreamId) reasons.push(c.subStreamId);
    byStream.set(c.streamCode, reasons);
  }
  return [...byStream].map(([streamCode, reasons], i) => ({ key: i, streamCode, reasons }));
}

// Tshwane's "Stream Classifications": a stream and its reasons per row; rows
// can be added and removed. The streams and reasons are Settings -> Streams.
export function ClassificationsDialog({
  visitId,
  current,
  onClose,
}: {
  visitId: string;
  current: VisitClassification[];
  onClose: () => void;
}) {
  const streams = useServiceStreams();
  const queryClient = useQueryClient();
  const [rows, setRows] = useState<Row[]>(() => {
    const existing = rowsFrom(current);
    return existing.length > 0 ? existing : [{ key: 0, streamCode: "", reasons: [] }];
  });
  const [showErrors, setShowErrors] = useState(false);

  const reasonsOf = (code: string) => (streams.get(code)?.subStreams ?? []).filter((s) => s.active);
  // A stream already on the visit may since have been switched off: keep it listed for its row.
  const streamOptions = (row: Row) =>
    streams.all
      .filter((s) => s.active || s.code === row.streamCode)
      .filter((s) => s.code === row.streamCode || !rows.some((r) => r.streamCode === s.code))
      .map((s) => ({ value: s.code, label: s.name }));
  const rowError = (row: Row) =>
    !row.streamCode
      ? "Choose a stream, or remove this row."
      : reasonsOf(row.streamCode).length > 0 && row.reasons.length === 0
        ? "Choose at least one reason."
        : undefined;
  const hasErrors = rows.some((r) => rowError(r));

  const save = useMutation({
    mutationFn: () =>
      setClassifications(
        visitId,
        rows.map((r) => ({ streamCode: r.streamCode, subStreamIds: r.reasons })),
      ),
    onSuccess: (care) => {
      queryClient.setQueryData(visitCareKey(visitId), care);
      // The classifications decide the consultation forms.
      void queryClient.invalidateQueries({ queryKey: consultationFormsKey(visitId) });
      onClose();
    },
  });

  const update = (key: number, change: Partial<Row>) =>
    setRows((all) => all.map((r) => (r.key === key ? { ...r, ...change } : r)));
  const canAddRow = streams.active.some((s) => !rows.some((r) => r.streamCode === s.code));

  return (
    <Modal
      open
      size="lg"
      title="Stream classifications"
      description="Choose each stream the patient is here for and the reasons under it. They decide the consultation forms."
      onClose={onClose}
      dismissible={!save.isPending}
      footer={
        <div className="flex w-full flex-wrap items-center justify-between gap-2">
          <Button
            variant="ghost"
            icon={<Plus className="size-4" aria-hidden />}
            disabled={!canAddRow}
            onClick={() => setRows((all) => [...all, { key: Math.max(-1, ...all.map((r) => r.key)) + 1, streamCode: "", reasons: [] }])}
          >
            Add a stream
          </Button>
          <div className="flex gap-2">
            <Button variant="secondary" onClick={onClose} disabled={save.isPending}>
              Cancel
            </Button>
            <Button
              loading={save.isPending}
              onClick={() => {
                setShowErrors(true);
                if (!hasErrors) save.mutate();
              }}
            >
              Save classifications
            </Button>
          </div>
        </div>
      }
    >
      <div className="flex flex-col gap-4">
        {rows.length === 0 && (
          <p className="rounded-xl bg-surface-sunken px-4 py-3 text-[13.5px] text-text-secondary">
            No classifications. Saving removes them all from the visit.
          </p>
        )}
        {rows.map((row, index) => {
          const reasons = reasonsOf(row.streamCode);
          const stream = streams.get(row.streamCode);
          const error = showErrors ? rowError(row) : undefined;
          return (
            <fieldset
              key={row.key}
              aria-label={`Classification ${index + 1}`}
              className="rounded-xl border border-border-subtle p-4"
            >
              <div className="flex items-end gap-3">
                {stream && (
                  <span
                    className="mb-1 flex size-9 shrink-0 items-center justify-center rounded-lg font-mono text-[16px] font-bold text-white"
                    style={{ backgroundColor: stream.colour }}
                    aria-hidden
                  >
                    {stream.ticketLetter}
                  </span>
                )}
                <div className="flex-1">
                  <Select
                    label="Stream"
                    required
                    placeholder="Select"
                    options={streamOptions(row)}
                    value={row.streamCode}
                    onChange={(e) => update(row.key, { streamCode: e.target.value, reasons: [] })}
                  />
                </div>
                <Button
                  variant="ghost"
                  aria-label={`Remove ${stream?.name ?? "this stream"}`}
                  icon={<Trash2 className="size-4" aria-hidden />}
                  onClick={() => setRows((all) => all.filter((r) => r.key !== row.key))}
                />
              </div>
              {row.streamCode && (
                <div className="mt-3">
                  <p className="mb-2 text-[13px] font-medium text-text-primary">
                    Reason {reasons.length > 0 && <span className="text-danger-500">*</span>}
                    <span className="ml-1.5 font-normal text-text-secondary">
                      {reasons.length > 0 ? "choose one or more" : `${stream?.name ?? "This stream"} has no reasons to choose`}
                    </span>
                  </p>
                  <div role="group" aria-label={`Reasons for ${stream?.name ?? "the stream"}`} className="flex flex-wrap gap-2">
                    {reasons.map((r) => {
                      const on = row.reasons.includes(r.id);
                      return (
                        <button
                          key={r.id}
                          type="button"
                          aria-pressed={on}
                          onClick={() =>
                            update(row.key, { reasons: on ? row.reasons.filter((x) => x !== r.id) : [...row.reasons, r.id] })
                          }
                          className={clsx(
                            "inline-flex min-h-9 items-center gap-1.5 rounded-full border px-3 py-1.5 text-[13px] font-medium transition-colors",
                            "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                            on
                              ? "border-brand-500 bg-brand-500/10 text-text-primary"
                              : "border-border-strong bg-surface-raised text-text-secondary hover:bg-surface-sunken",
                          )}
                        >
                          {on && <Check className="size-3.5 text-brand-600" aria-hidden />}
                          {r.name}
                        </button>
                      );
                    })}
                  </div>
                </div>
              )}
              {error && <p className="mt-2 text-[12.5px] text-critical-600">{error}</p>}
            </fieldset>
          );
        })}
        {save.isError && (
          <p role="alert" className="rounded-lg bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
            {save.error instanceof ApiError ? save.error.message : "The classifications weren't saved. Try again."}
          </p>
        )}
      </div>
    </Modal>
  );
}
