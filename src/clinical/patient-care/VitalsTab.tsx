import { Link } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import { HeartPulse, Plus } from "lucide-react";
import { getVisitVitals, RECAPTURE_REASON_LABEL } from "@/shared/api/triage";
import type { VisitLookup } from "@/shared/api/visits";
import { Card } from "@/shared/components/Card";
import { readingValues } from "@/clinical/VitalsPage";
import { formatDateTime } from "./format";

// The vitals taken on this visit (in the vitals room or here), newest first.
// "Add new vitals" opens Clinical Services -> Vitals for this visit, which
// asks why they're being taken again and comes back here.
export function VitalsTab({ visit, canRecord }: { visit: VisitLookup; canRecord: boolean }) {
  const readings = useQuery({
    queryKey: ["visit-vitals", visit.visitId],
    queryFn: () => getVisitVitals(visit.visitId),
  });
  const active = (readings.data?.items ?? []).filter((r) => r.status === "ACTIVE").reverse();
  const names = readings.data?.capturedByNames ?? {};

  return (
    <Card className="p-5">
      <div className="mb-4 flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="text-[15px] font-semibold text-text-primary">Vitals</h2>
          <p className="mt-0.5 text-[13px] text-text-secondary">
            {active.length === 0 ? "No vitals taken on this visit yet." : "Taken on this visit, newest first."}
          </p>
        </div>
        {canRecord && (
          <Link
            to={`/app/clinical/vitals?visitId=${visit.visitId}&back=care`}
            className="inline-flex h-11 items-center gap-2 rounded-lg bg-brand-600 px-4 text-[14px] font-medium text-white hover:bg-brand-700 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
          >
            <Plus className="size-4" aria-hidden /> Add new vitals
          </Link>
        )}
      </div>
      {readings.isLoading ? (
        <p className="text-[13px] text-text-secondary">Loading vitals…</p>
      ) : (
        <ol className="flex flex-col gap-3">
          {active.map((r, i) => (
            <li key={r.id} className="rounded-xl border border-border-subtle p-4">
              <p className="mb-2 flex flex-wrap items-center gap-2 text-[13px] text-text-secondary">
                <HeartPulse className="size-4 text-brand-600" aria-hidden />
                <span className="font-medium text-text-primary">{formatDateTime(r.observedAt)}</span>
                {names[r.capturedByUserId] && <span>· {names[r.capturedByUserId]}</span>}
                {i === 0 && active.length > 1 && (
                  <span className="rounded-full bg-brand-50 px-2 py-0.5 text-[11.5px] font-semibold text-brand-700">Latest</span>
                )}
                {r.recaptureReason && <span>· retaken ({RECAPTURE_REASON_LABEL[r.recaptureReason].toLowerCase()})</span>}
              </p>
              <dl className="flex flex-wrap gap-2">
                {readingValues(r).map((v) => (
                  <div key={v.label} className="rounded-lg bg-surface-sunken px-3 py-1.5">
                    <dt className="text-[11px] uppercase tracking-wide text-text-secondary">{v.label}</dt>
                    <dd className="text-[14px] font-semibold text-text-primary">{v.value}</dd>
                  </div>
                ))}
              </dl>
            </li>
          ))}
        </ol>
      )}
    </Card>
  );
}
