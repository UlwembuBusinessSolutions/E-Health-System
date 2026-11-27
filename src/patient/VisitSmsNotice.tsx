import { MessageSquare } from "lucide-react";
import type { Visit } from "@/shared/api/visits";

export function VisitSmsNotice({ visit }: { visit: Visit }) {
  if (!visit.smsStatus) return null;
  const messages = {
    SENT: `Visit number SMS accepted for sending to ${visit.smsMobileNumber}.`,
    NOT_CONFIGURED: "SMS not sent: ask your administrator to enable SMS in Settings.",
    NO_MOBILE_NUMBER: "SMS not sent: the patient has no saved mobile number. Give them their visit number.",
    INVALID_MOBILE_NUMBER: "SMS not sent: the patient's saved contact number is not a valid South African mobile number. Give them their visit number.",
    FAILED: "The visit SMS could not be confirmed. Give the patient their visit number.",
    PENDING: "SMS confirmation is not yet available. Give the patient their visit number.",
  };
  return (
    <div role="status" className={`flex w-full items-start gap-2 rounded-xl px-4 py-3 text-left text-[13.5px] ${visit.smsStatus === "SENT" ? "bg-brand-500/10 text-text-accent" : "bg-surface-sunken text-text-secondary"}`}>
      <MessageSquare className="mt-0.5 size-4 shrink-0" aria-hidden />
      <span>{messages[visit.smsStatus]}</span>
    </div>
  );
}
