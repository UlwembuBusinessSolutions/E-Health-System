import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { HeartPulse, Mail, MapPin, Phone } from "lucide-react";
import { updateContactDetails, type Patient } from "@/shared/api/patients";
import { ApiError } from "@/shared/api/client";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { FormRow } from "@/shared/components/FormRow";
import { ChoiceChips } from "@/shared/components/ChoiceChips";
import { MEDICAL_AID_PROVIDERS_KEY, useMedicalAidSuggestions } from "@/shared/lib/useMedicalAidSuggestions";

const YES_NO = [
  { value: "YES" as const, label: "Yes" },
  { value: "NO" as const, label: "No" },
];
const PHONE = /^\+?[0-9]{9,15}$/;
const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

// Reception's edit of how to reach the patient and their medical aid (any
// staff member who registers patients, not only an administrator). Names,
// ID and passport stay an administrator's edit. A reason is required and kept
// in the record's change history.
export function ContactDetailsForm({ patient, onDone }: { patient: Patient; onDone: () => void }) {
  const queryClient = useQueryClient();
  const [contactNumber, setContactNumber] = useState(patient.contactNumber);
  const [address, setAddress] = useState(patient.address);
  const [email, setEmail] = useState(patient.email ?? "");
  const [hasMedicalAid, setHasMedicalAid] = useState<"YES" | "NO">(patient.medicalAidProvider ? "YES" : "NO");
  const [provider, setProvider] = useState(patient.medicalAidProvider ?? "");
  const [memberNumber, setMemberNumber] = useState(patient.medicalAidNumber ?? "");
  const [reason, setReason] = useState("");
  const [tried, setTried] = useState(false);
  const schemes = useMedicalAidSuggestions(hasMedicalAid === "YES");

  const errors = {
    contactNumber: !PHONE.test(contactNumber.trim()) ? "Enter a valid contact number, e.g. 0821234567" : null,
    address: !address.trim() ? "Street address is required" : null,
    email: email.trim() && !EMAIL.test(email.trim()) ? "Enter a valid email address" : null,
    provider: hasMedicalAid === "YES" && !provider.trim() ? "Enter the patient's medical aid" : null,
    reason: !reason.trim() ? "Say why the details changed" : null,
  };
  const valid = Object.values(errors).every((e) => !e);

  const save = useMutation({
    mutationFn: () =>
      updateContactDetails(patient.id, {
        contactNumber: contactNumber.trim(),
        address: address.trim(),
        email: email.trim() || undefined,
        medicalAidProvider: hasMedicalAid === "YES" ? provider.trim() : undefined,
        medicalAidNumber: hasMedicalAid === "YES" ? memberNumber.trim() || undefined : undefined,
        reason: reason.trim(),
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ["patients", patient.id] });
      queryClient.invalidateQueries({ queryKey: MEDICAL_AID_PROVIDERS_KEY });
      onDone();
    },
  });
  const show = (field: keyof typeof errors) => (tried ? (errors[field] ?? undefined) : undefined);

  return (
    <form
      className="flex flex-col gap-4"
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        setTried(true);
        if (valid) save.mutate();
      }}
    >
      <FormRow>
        <Input
          label="Contact number"
          required
          icon={<Phone className="size-4" aria-hidden />}
          value={contactNumber}
          onChange={(e) => setContactNumber(e.target.value)}
          error={show("contactNumber")}
        />
        <Input
          label="Email"
          type="email"
          icon={<Mail className="size-4" aria-hidden />}
          placeholder="Optional"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          error={show("email")}
        />
      </FormRow>
      <Input
        label="Street address"
        required
        icon={<MapPin className="size-4" aria-hidden />}
        hint={!show("address") ? "Suburb, city, province, postal code and ward are under Registration details." : undefined}
        value={address}
        onChange={(e) => setAddress(e.target.value)}
        error={show("address")}
      />
      <ChoiceChips
        label="Does the patient have medical aid?"
        options={YES_NO}
        value={hasMedicalAid}
        onChange={setHasMedicalAid}
      />
      {hasMedicalAid === "YES" && (
        <FormRow>
          <Input
            label="Medical aid provider"
            required
            icon={<HeartPulse className="size-4" aria-hidden />}
            list="contact-medical-aid-suggestions"
            value={provider}
            onChange={(e) => setProvider(e.target.value)}
            error={show("provider")}
          />
          <Input label="Medical aid number" value={memberNumber} onChange={(e) => setMemberNumber(e.target.value)} />
          <datalist id="contact-medical-aid-suggestions">
            {schemes.map((name) => (
              <option key={name} value={name} />
            ))}
          </datalist>
        </FormRow>
      )}
      <Input
        label="Reason for the change"
        required
        placeholder="e.g. New phone number; joined from another clinic"
        hint={!show("reason") ? "Kept in the record's change history." : undefined}
        value={reason}
        onChange={(e) => setReason(e.target.value)}
        error={show("reason")}
      />
      {save.isError && (
        <p role="alert" className="text-[13.5px] text-critical-600">
          {save.error instanceof ApiError ? save.error.message : "Couldn't save the details. Try again."}
        </p>
      )}
      <div className="flex justify-end gap-2">
        <Button type="button" variant="secondary" size="md" onClick={onDone}>
          Cancel
        </Button>
        <Button type="submit" size="md" loading={save.isPending}>
          Save contact details
        </Button>
      </div>
    </form>
  );
}
