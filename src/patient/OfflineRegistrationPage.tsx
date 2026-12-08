import { useState, type FormEvent } from "react";
import { CloudOff } from "lucide-react";
import { useOffline } from "@/offline/OfflineContext";
import type { RegisterPatientPayload } from "@/shared/api/patients";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { PageHeader } from "@/shared/components/PageHeader";

const inputClass = "h-11 w-full rounded-lg border border-border-strong bg-surface-raised px-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100";

export function OfflineRegistrationPage() {
  const offline = useOffline();
  const [firstName, setFirstName] = useState("");
  const [lastName, setLastName] = useState("");
  const [idNumber, setIdNumber] = useState("");
  const [dateOfBirth, setDateOfBirth] = useState("");
  const [gender, setGender] = useState<"MALE" | "FEMALE" | "OTHER" | "">("");
  const [address, setAddress] = useState("");
  const [contactNumber, setContactNumber] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [saving, setSaving] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setSaved(false);
    if (!offline.supported) {
      setError("This browser cannot securely store offline registrations.");
      return;
    }
    if (!offline.unlocked && !(await offline.requestUnlock())) return;

    const payload: RegisterPatientPayload = {
      firstName: firstName.trim(),
      lastName: lastName.trim(),
      nationality: idNumber.trim() ? "SOUTH_AFRICAN" : "NON_SOUTH_AFRICAN",
      idNumber: idNumber.trim() || undefined,
      dateOfBirth: dateOfBirth || undefined,
      gender: gender || undefined,
      address: address.trim(),
      contactNumber: contactNumber.trim(),
    };
    setSaving(true);
    try {
      await offline.saveOffline(payload);
      setSaved(true);
      setFirstName(""); setLastName(""); setIdNumber(""); setDateOfBirth("");
      setGender(""); setAddress(""); setContactNumber("");
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "The registration could not be saved on this device.");
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className="flex flex-col gap-5">
      <PageHeader title="Offline patient registration" description="Save a registration securely on this device and sync it when the clinic is online." />
      <Card className="p-5 sm:p-7">
        <div className="mb-5 flex items-start gap-3 rounded-xl border border-amber-500/25 bg-amber-50 p-4 text-amber-800">
          <CloudOff className="mt-0.5 size-5 shrink-0" aria-hidden />
          <p className="text-[13px]">Offline records stay encrypted on this device until they sync. An MPI number is issued after synchronization.</p>
        </div>
        <form onSubmit={submit} className="grid gap-4 sm:grid-cols-2">
          <label className="flex flex-col gap-1.5 text-[13px] font-medium">First name<input className={inputClass} required value={firstName} onChange={(event) => setFirstName(event.target.value)} /></label>
          <label className="flex flex-col gap-1.5 text-[13px] font-medium">Last name<input className={inputClass} required value={lastName} onChange={(event) => setLastName(event.target.value)} /></label>
          <label className="flex flex-col gap-1.5 text-[13px] font-medium">South African ID number<input className={inputClass} inputMode="numeric" value={idNumber} onChange={(event) => setIdNumber(event.target.value)} /></label>
          <label className="flex flex-col gap-1.5 text-[13px] font-medium">Date of birth (if no SA ID)<input className={inputClass} type="date" value={dateOfBirth} onChange={(event) => setDateOfBirth(event.target.value)} /></label>
          <label className="flex flex-col gap-1.5 text-[13px] font-medium">Gender<select className={inputClass} value={gender} onChange={(event) => setGender(event.target.value as typeof gender)}><option value="">Choose</option><option value="FEMALE">Female</option><option value="MALE">Male</option><option value="OTHER">Other</option></select></label>
          <label className="flex flex-col gap-1.5 text-[13px] font-medium">Contact number<input className={inputClass} required value={contactNumber} onChange={(event) => setContactNumber(event.target.value)} /></label>
          <label className="flex flex-col gap-1.5 text-[13px] font-medium sm:col-span-2">Address<input className={inputClass} required value={address} onChange={(event) => setAddress(event.target.value)} /></label>
          {error && <p role="alert" className="text-sm text-danger-600 sm:col-span-2">{error}</p>}
          {saved && <p role="status" className="text-sm text-emerald-700 sm:col-span-2">Saved securely on this device. It will sync automatically when online.</p>}
          <div className="sm:col-span-2"><Button type="submit" loading={saving} disabled={saving}>Save offline registration</Button></div>
        </form>
      </Card>
    </div>
  );
}
