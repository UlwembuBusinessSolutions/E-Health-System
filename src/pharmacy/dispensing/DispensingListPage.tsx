import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useNavigate } from "react-router-dom";
import { Megaphone, Pill } from "lucide-react";
import { PageHeader } from "@/shared/components/PageHeader";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import { Card } from "@/shared/components/Card";
import { ApiError } from "@/shared/api/client";
import { callPrescriptionPatient, dispenseOrderKey, dispensingListKey, listDispensing, type DispensingState } from "@/shared/api/dispenseOrder";
import { hhmm, rands } from "@/shared/api/generatePrescription";
import { useFacilitySelection } from "../lib/useFacilitySelection";
import { SearchPanel } from "./SearchPanel";
import { StockArrivalsBanner } from "./StockArrivalsBanner";

const today = () => new Date().toLocaleDateString("en-CA");
const STATE_LABEL: Record<string, string> = { WAITING: "Prescribed", DONE: "Dispensed", RETURNED: "Returned to clinic" };

// Pharmacy → Dispensing (Tshwane's Dispensing list): the day's
// prescriptions at the pharmacy, filtered by clinic, dates and status, with
// "Call name" for the patient's ticket and "Dispense" for the order page.
export function DispensingListPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { facilities, facilityId, selectFacility } = useFacilitySelection();
  const [from, setFrom] = useState(today());
  const [to, setTo] = useState(today());
  const [state, setState] = useState<DispensingState>("WAITING");
  const [clinic, setClinic] = useState("");
  const [q, setQ] = useState("");
  const [message, setMessage] = useState<string | null>(null);

  const list = useQuery({
    queryKey: dispensingListKey(facilityId, from, to, state),
    queryFn: () => listDispensing(facilityId, from, to, state),
    enabled: !!facilityId,
    refetchInterval: 30_000,
  });
  const call = useMutation({
    mutationFn: callPrescriptionPatient,
    onMutate: () => setMessage(null),
    onSuccess: (r, prescriptionId) => {
      setMessage(`Ticket ${r.ticket} called to the pharmacy counter.`);
      void queryClient.invalidateQueries({ queryKey: ["dispensing-list"] });
      void queryClient.invalidateQueries({ queryKey: dispenseOrderKey(prescriptionId) });
      void queryClient.invalidateQueries({ queryKey: ["queue"] });
    },
    onError: (e) => setMessage(e instanceof ApiError ? e.message : "The patient couldn't be called."),
  });
  const open = (id: string) => navigate(`/app/pharmacy/dispensing/${id}?facilityId=${facilityId}`);

  const rows = (list.data ?? []).filter(
    (r) =>
      (!clinic || r.clinicId === clinic) &&
      (!q.trim() || `${r.patientName} ${r.mpiNumber} ${r.serialNumber} ${r.ticket ?? ""}`.toLowerCase().includes(q.trim().toLowerCase())),
  );
  const clinics = [...new Map((list.data ?? []).filter((r) => r.clinicId).map((r) => [r.clinicId as string, r.clinicName ?? ""])).entries()];

  return (
    <div className="flex flex-col gap-5">
      <PageHeader title="Dispensing" description="Prescriptions sent to the pharmacy. Call the patient, then dispense." />
      {facilityId && (
        <>
          <SearchPanel facilityId={facilityId} openedId={null} onOpen={open} />
          <StockArrivalsBanner facilityId={facilityId} onReview={open} />
        </>
      )}
      <Card className="p-4">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-6">
          {facilities.length > 1 && (
            <Select label="Pharmacy" value={facilityId} options={facilities.map((f) => ({ value: f.id, label: f.name }))} onChange={(e) => selectFacility(e.target.value)} />
          )}
          <Select
            label="Clinic"
            value={clinic}
            options={[{ value: "", label: "All clinics" }, ...clinics.map(([id, name]) => ({ value: id, label: name }))]}
            onChange={(e) => setClinic(e.target.value)}
          />
          <Input label="From" type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} />
          <Input label="To" type="date" value={to} min={from} onChange={(e) => setTo(e.target.value)} />
          <Select
            label="Status"
            value={state}
            options={[
              { value: "WAITING", label: "Prescribed (to dispense)" },
              { value: "DONE", label: "Dispensed" },
              { value: "RETURNED", label: "Returned to clinic" },
              { value: "ALL", label: "All" },
            ]}
            onChange={(e) => setState(e.target.value as DispensingState)}
          />
          <Input label="Search" placeholder="Name, MPI, RX or ticket" value={q} onChange={(e) => setQ(e.target.value)} />
        </div>
        {message && (
          <p role="status" className="mt-3 text-[13px] text-text-primary">
            {message}
          </p>
        )}
      </Card>

      <Card className="overflow-x-auto p-0">
        <table className="w-full min-w-[960px] text-left text-[13px]">
          <thead className="border-b border-border-subtle bg-surface-sunken/60 text-[12px] uppercase tracking-wide text-text-secondary">
            <tr>
              {["#", "Time", "Ticket", "Patient", "Prescription", "Clinic", "Prescriber", "Items", "Follow-up", "Status", "Action"].map((h) => (
                <th key={h} className="px-3 py-2 font-semibold">
                  {h}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {list.isLoading && (
              <tr>
                <td colSpan={11} className="px-3 py-6 text-center text-text-secondary">
                  Loading…
                </td>
              </tr>
            )}
            {list.isError && (
              <tr>
                <td colSpan={11} className="px-3 py-6 text-center text-critical-600">
                  {list.error instanceof ApiError ? list.error.message : "The list couldn't be loaded."}
                </td>
              </tr>
            )}
            {list.data && rows.length === 0 && (
              <tr>
                <td colSpan={11} className="px-3 py-10 text-center text-text-secondary">
                  <Pill className="mx-auto mb-2 size-5" aria-hidden />
                  No prescriptions for these filters.
                </td>
              </tr>
            )}
            {rows.map((r, i) => (
              <tr key={r.prescriptionId} className="border-b border-border-subtle last:border-0 hover:bg-surface-sunken/40">
                <td className="px-3 py-2 text-text-secondary">{i + 1}</td>
                <td className="px-3 py-2 whitespace-nowrap">
                  {new Date(r.createdAt).toLocaleString("en-ZA", { day: "2-digit", month: "short", hour: "2-digit", minute: "2-digit" })}
                </td>
                <td className="px-3 py-2">
                  <span className="font-mono font-semibold">{r.ticket ?? "—"}</span>
                  {r.ticketStatus && <span className="ml-1 text-[11.5px] text-text-secondary">{r.ticketStatus.toLowerCase()}</span>}
                </td>
                <td className="px-3 py-2">
                  <div className="font-medium text-text-primary">{r.patientName}</div>
                  <div className="font-mono text-[11.5px] text-text-secondary">{r.mpiNumber}</div>
                </td>
                <td className="px-3 py-2 font-mono">{r.serialNumber}</td>
                <td className="px-3 py-2">{r.clinicName ?? "—"}</td>
                <td className="px-3 py-2">{r.prescriberName ?? "—"}</td>
                <td className="px-3 py-2">
                  {r.items}
                  {r.state === "WAITING" && r.itemsWaiting < r.items && <span className="text-text-secondary"> ({r.itemsWaiting} left)</span>}
                  {r.totalCost != null && <div className="text-[11.5px] text-text-secondary">{rands(r.totalCost)}</div>}
                </td>
                <td className="px-3 py-2 whitespace-nowrap">{r.followUpDate ? `${r.followUpDate} ${hhmm(r.followUpTime)}` : "—"}</td>
                <td className="px-3 py-2">
                  <span
                    className={`rounded-full px-2 py-0.5 text-[11.5px] font-semibold ${
                      r.state === "WAITING" ? "bg-warning-50 text-warning-600" : r.state === "DONE" ? "bg-success-50 text-success-600" : "bg-critical-50 text-critical-600"
                    }`}
                  >
                    {STATE_LABEL[r.state]}
                  </span>
                </td>
                <td className="px-3 py-2">
                  <div className="flex gap-1.5">
                    <Button variant={r.state === "WAITING" ? "primary" : "secondary"} onClick={() => open(r.prescriptionId)}>
                      {r.state === "WAITING" ? "Dispense" : "View"}
                    </Button>
                    {r.state === "WAITING" && r.ticket && ["ISSUED", "CALLED", "MISSED"].includes(r.ticketStatus ?? "") && (
                      <Button variant="ghost" loading={call.isPending && call.variables === r.prescriptionId} onClick={() => call.mutate(r.prescriptionId)}>
                        <Megaphone className="size-3.5" aria-hidden /> {r.ticketStatus === "CALLED" ? "Recall" : "Call name"}
                      </Button>
                    )}
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>
    </div>
  );
}
