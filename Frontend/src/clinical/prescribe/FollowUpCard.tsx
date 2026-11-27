import { useQuery } from "@tanstack/react-query";
import { CalendarClock } from "lucide-react";
import { Card } from "@/shared/components/Card";
import { getFollowUpDay, hhmm } from "@/shared/api/generatePrescription";

export interface FollowUpDraft {
  date: string;
  time: string;
  reason: string;
  staffId: string;
  notes: string;
}

export const EMPTY_FOLLOW_UP: FollowUpDraft = { date: "", time: "", reason: "FOLLOW_UP", staffId: "", notes: "" };

const field = "mt-1 w-full rounded-lg border border-border-strong bg-surface-raised px-3 py-2 text-[14px] text-text-primary outline-none focus:border-brand-400";
const tomorrow = () => {
  const d = new Date();
  d.setDate(d.getDate() + 1);
  return d.toLocaleDateString("en-CA");
};

// Tshwane's "Follow Up Visit Date": Date, then the clinic's schedule for
// that day, then one appointment slot. It is booked at the clinic with the
// prescription and shows under the patient (Appointments) and in the diary.
export function FollowUpCard({ clinicId, value, onChange }: { clinicId: string; value: FollowUpDraft; onChange: (v: FollowUpDraft) => void }) {
  const day = useQuery({
    queryKey: ["follow-up-day", clinicId, value.date, value.staffId],
    queryFn: () => getFollowUpDay(clinicId, value.date, value.staffId || null),
    enabled: !!value.date,
  });
  const set = (change: Partial<FollowUpDraft>) => onChange({ ...value, ...change });
  const d = day.data;
  return (
    <Card className="p-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="flex items-center gap-2 text-[15px] font-semibold text-text-primary">
          <CalendarClock className="size-4" aria-hidden /> Follow Up Visit Date
        </h2>
        {value.date && (
          <button type="button" className="text-[13px] text-text-secondary underline" onClick={() => onChange(EMPTY_FOLLOW_UP)}>
            No follow-up
          </button>
        )}
      </div>
      <div className="mt-3 grid gap-3 md:grid-cols-4">
        <label className="text-[13px] font-medium text-text-primary">
          Date
          <input type="date" min={tomorrow()} className={field} value={value.date} onChange={(e) => set({ date: e.target.value, time: "" })} />
        </label>
        <label className="text-[13px] font-medium text-text-primary">
          Reason
          <select className={field} value={value.reason} onChange={(e) => set({ reason: e.target.value })} disabled={!value.date}>
            {(d?.reasons ?? [{ code: "FOLLOW_UP", label: "Follow-up visit" }]).map((r) => (
              <option key={r.code} value={r.code}>
                {r.label}
              </option>
            ))}
          </select>
        </label>
        <label className="text-[13px] font-medium text-text-primary">
          With (optional)
          <select className={field} value={value.staffId} onChange={(e) => set({ staffId: e.target.value, time: "" })} disabled={!value.date}>
            <option value="">Any clinician</option>
            {(d?.clinicians ?? []).map((c) => (
              <option key={c.id} value={c.id}>
                {c.name}
                {c.designation ? ` (${c.designation})` : ""}
              </option>
            ))}
          </select>
        </label>
        <label className="text-[13px] font-medium text-text-primary">
          Appointment slot
          <input className={field} readOnly value={value.time ? `${hhmm(value.time)} · ${d?.facilityName ?? ""}` : ""} placeholder="Select a slot below" />
        </label>
      </div>
      {value.date && (
        <div className="mt-3">
          {day.isLoading && <p className="text-[13px] text-text-secondary">Loading the clinic schedule…</p>}
          {d && !d.open && <p className="text-[13px] font-medium text-critical-600">{d.closedReason}</p>}
          {d && d.open && (
            <>
              <p className="text-[12.5px] text-text-secondary">
                Clinic schedule, {d.facilityName}: {d.booked} booked
                {d.dailyLimit != null ? ` of ${d.dailyLimit} (${d.remaining} left)` : ""}. Pick one slot.
              </p>
              <div className="mt-2 flex flex-wrap gap-1.5" role="radiogroup" aria-label="Appointment slot">
                {d.slots.map((s) => {
                  const on = value.time === s.time;
                  return (
                    <button
                      key={s.time}
                      type="button"
                      role="radio"
                      aria-checked={on}
                      disabled={!s.available}
                      title={s.unavailableReason ?? `${s.booked} booked`}
                      onClick={() => set({ time: on ? "" : s.time })}
                      className={`rounded-lg border px-2.5 py-1.5 text-[12.5px] font-medium ${
                        on
                          ? "border-brand-500 bg-brand-500 text-white"
                          : s.available
                            ? "border-success-500/50 text-success-600 hover:bg-success-50"
                            : "cursor-not-allowed border-border-subtle text-text-tertiary line-through"
                      }`}
                    >
                      {hhmm(s.time)}
                      <span className="ml-1 text-[11px] opacity-80">[{s.booked}]</span>
                    </button>
                  );
                })}
              </div>
            </>
          )}
          <input
            className={`${field} mt-2`}
            maxLength={500}
            placeholder="Note for the follow-up (optional)"
            value={value.notes}
            onChange={(e) => set({ notes: e.target.value })}
          />
        </div>
      )}
    </Card>
  );
}
