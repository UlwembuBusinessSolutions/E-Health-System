import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ClipboardList } from "lucide-react";
import { ApiError } from "@/shared/api/client";
import {
  consultationFormLinksKey,
  getConsultationFormLinks,
  setConsultationFormLink,
} from "@/shared/api/patientCare";
import { Button } from "@/shared/components/Button";
import { Modal } from "@/pharmacy/components/Modal";

// Settings -> Streams: the consultation forms a reason (or a stream without
// reasons) opens on Patient Care -> Consultation. None chosen: the general
// consultation form. The patient's age and sex still decide which of the
// chosen forms show (an adult doesn't get the child forms).
export function ConsultationFormsButton({
  streamCode,
  subStreamId,
  name,
}: {
  streamCode: string;
  subStreamId: string | null;
  name: string;
}) {
  const links = useQuery({ queryKey: consultationFormLinksKey, queryFn: getConsultationFormLinks, staleTime: 60_000 });
  const [open, setOpen] = useState(false);
  const chosen =
    links.data?.links.find((l) => l.streamCode === streamCode && (l.subStreamId ?? null) === subStreamId)?.formCodes ?? [];
  return (
    <>
      <button
        type="button"
        onClick={() => setOpen(true)}
        disabled={!links.data}
        aria-label={`Consultation forms for ${name}`}
        className="inline-flex shrink-0 items-center gap-1 rounded-md px-2 py-1 text-[12.5px] font-medium text-brand-600 hover:bg-brand-50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400 disabled:opacity-50"
      >
        <ClipboardList className="size-3.5" aria-hidden />
        {chosen.length === 0 ? "General form" : `${chosen.length} form${chosen.length === 1 ? "" : "s"}`}
      </button>
      {open && links.data && (
        <PickerDialog
          name={name}
          streamCode={streamCode}
          subStreamId={subStreamId}
          forms={links.data.forms}
          initial={chosen}
          onClose={() => setOpen(false)}
        />
      )}
    </>
  );
}

function PickerDialog({
  name,
  streamCode,
  subStreamId,
  forms,
  initial,
  onClose,
}: {
  name: string;
  streamCode: string;
  subStreamId: string | null;
  forms: Array<{ code: string; title: string; forWhom: string }>;
  initial: string[];
  onClose: () => void;
}) {
  const queryClient = useQueryClient();
  const [picked, setPicked] = useState<string[]>(initial);
  const [error, setError] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: () => setConsultationFormLink({ streamCode, subStreamId, formCodes: picked }),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: consultationFormLinksKey });
      void queryClient.invalidateQueries({ queryKey: ["consultation-forms"] });
      onClose();
    },
    onError: (e) => setError(e instanceof ApiError ? e.message : "The forms weren't saved. Try again."),
  });
  const toggle = (code: string) => setPicked((p) => (p.includes(code) ? p.filter((c) => c !== code) : [...p, code]));
  return (
    <Modal
      open
      size="lg"
      title={`Consultation forms for ${name}`}
      description="The forms this opens on Patient Care → Consultation. Each patient only sees the forms meant for their age and sex. With none chosen, the general consultation form is used."
      onClose={onClose}
      dismissible={!save.isPending}
      footer={
        <div className="flex w-full justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={save.isPending}>
            Cancel
          </Button>
          <Button loading={save.isPending} onClick={() => save.mutate()}>
            Save
          </Button>
        </div>
      }
    >
      {error && (
        <p role="alert" className="mb-3 rounded-lg border border-critical-500/40 bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
          {error}
        </p>
      )}
      <ul className="grid gap-1.5 sm:grid-cols-2">
        {forms.map((f) => (
          <li key={f.code}>
            <label className="flex cursor-pointer items-start gap-2.5 rounded-lg border border-border-subtle px-3 py-2 hover:bg-surface-sunken">
              <input
                type="checkbox"
                className="mt-0.5 size-4 accent-brand-500"
                checked={picked.includes(f.code)}
                onChange={() => toggle(f.code)}
              />
              <span className="min-w-0">
                <span className="block text-[13.5px] font-medium text-text-primary">{f.title}</span>
                <span className="block text-[12px] text-text-secondary">{f.forWhom}</span>
              </span>
            </label>
          </li>
        ))}
      </ul>
    </Modal>
  );
}
