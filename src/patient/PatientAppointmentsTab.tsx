import { useQuery } from "@tanstack/react-query";
import { CalendarClock } from "lucide-react";
import { Card } from "@/shared/components/Card";
import { getPatientAppointments, hhmm, patientAppointmentsKey } from "@/shared/api/generatePrescription";

// The patient's appointments at every clinic: follow-up dates booked with a
// prescription (Generate Prescription → Follow Up Visit Date) and diary
// bookings. What is still to come is first, soonest first.
export function PatientAppointmentsTab({ patientId }: { patientId: string }) {
  const query = useQuery({ queryKey: patientAppointmentsKey(patientId), queryFn: () => getPatientAppointments(patientId) });
  if (query.isLoading) return <Card className="p-5 text-[14px] text-text-secondary">Loading appointments…</Card>;
  if (query.isError) return <Card className="p-5 text-[14px] text-critical-600">The appointments couldn&apos;t be loaded.</Card>;
  const items = query.data ?? [];
  if (items.length === 0) return <Card className="p-5 text-[14px] text-text-secondary">No appointments or follow-up dates yet.</Card>;
  const next = items.find((a) => a.upcoming);
  return (
    <div className="flex flex-col gap-3">
      {next && (
        <Card className="flex items-center gap-3 border-brand-400/50 p-4">
          <CalendarClock className="size-5 text-brand-600" aria-hidden />
          <p className="text-[14px] text-text-primary">
            Next: <strong>{new Date(`${next.date}T00:00`).toLocaleDateString("en-ZA", { weekday: "long", day: "numeric", month: "long", year: "numeric" })}</strong> at{" "}
            <strong>{hhmm(next.time)}</strong> · {next.reason ?? "Appointment"} · {next.facilityName}
          </p>
        </Card>
      )}
      <Card className="overflow-x-auto p-0">
        <table className="w-full min-w-[720px] text-left text-[13px]">
          <thead className="border-b border-border-subtle bg-surface-sunken/60 text-[12px] uppercase tracking-wide text-text-secondary">
            <tr>
              {["Date", "Time", "Reason", "Clinic", "With", "From prescription", "Booked by", "Status"].map((h) => (
                <th key={h} className="px-3 py-2 font-semibold">
                  {h}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {items.map((a) => (
              <tr key={a.id} className="border-b border-border-subtle last:border-0">
                <td className="px-3 py-2 whitespace-nowrap">{a.date}</td>
                <td className="px-3 py-2">{hhmm(a.time)}</td>
                <td className="px-3 py-2">
                  {a.reason ?? a.serviceCode.replace(/_/g, " ").toLowerCase()}
                  {a.notes && <div className="text-[12px] text-text-secondary">{a.notes}</div>}
                </td>
                <td className="px-3 py-2">{a.facilityName ?? "—"}</td>
                <td className="px-3 py-2">{a.assignedStaffName ?? "Any clinician"}</td>
                <td className="px-3 py-2 font-mono">{a.prescriptionSerial ?? "—"}</td>
                <td className="px-3 py-2">{a.bookedByName ?? "Patient portal"}</td>
                <td className="px-3 py-2">
                  {a.status === "CANCELLED" ? (
                    <span className="text-critical-600" title={a.cancelReason ?? undefined}>
                      Cancelled{a.cancelReason ? ` — ${a.cancelReason}` : ""}
                    </span>
                  ) : a.upcoming ? (
                    <span className="font-medium text-success-600">Upcoming</span>
                  ) : (
                    <span className="text-text-secondary">Past</span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
    </div>
  );
}
