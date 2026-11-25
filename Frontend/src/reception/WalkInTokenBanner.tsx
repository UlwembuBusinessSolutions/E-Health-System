import { useMutation, useQuery, useQueryClient, type UseMutationResult } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { CheckCircle2, CircleAlert, Link2, Loader2, Printer, Ticket } from "lucide-react";
import { completeTokenRegistration, type QueueEntry } from "@/shared/api/queue";
import { searchPatients } from "@/shared/api/patients";
import { ApiError } from "@/shared/api/client";
import { Button } from "@/shared/components/Button";
import { printQueueTicket } from "@/shared/lib/printTicket";
import { useServiceStreams } from "@/shared/lib/useServiceStreams";

function laneName(entry: QueueEntry, streamLabel: (code: string) => string): string {
  return entry.token.tokenType === "PHARMACY" ? "pharmacy" : streamLabel(entry.token.serviceStream);
}

// Shown above the registration form when it was opened from a walk-in's token
// (Register patient / Register now). Explains that they keep their ticket, and
// catches the case where the person is in fact already registered (same ID
// number): then the token is simply linked to that patient instead.
export function WalkInTokenBanner({ entry }: { entry: QueueEntry }) {
  const queryClient = useQueryClient();
  const streams = useServiceStreams();
  const idNumber = entry.intake?.idNumber ?? "";
  const ownerQuery = useQuery({
    queryKey: ["walk-in-id-owner", idNumber],
    queryFn: () => searchPatients(idNumber),
    enabled: entry.token.awaitingRegistration && idNumber.length === 13,
  });
  const owner = (ownerQuery.data ?? []).find((patient) => patient.idNumber === idNumber) ?? null;
  const link = useMutation({
    mutationFn: (patientId: string) => completeTokenRegistration(entry.token.id, patientId),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["queue"] }),
  });

  if (!entry.token.awaitingRegistration || link.isSuccess) {
    // Linking a medicine-collection walk-in moves them to the pharmacy with a new token.
    const now = link.data ?? entry;
    return (
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-brand-500/40 bg-brand-500/10 px-4 py-3">
        <p className="flex items-center gap-2 text-[13.5px] text-text-accent">
          <CheckCircle2 className="size-4 shrink-0" aria-hidden />
          Token {now.token.tokenCode} is registered and waiting in the {laneName(now, streams.label)} queue.
        </p>
        <Link to="/app/reception/queue" className="text-[13.5px] font-medium text-text-accent hover:underline">
          Back to the queue
        </Link>
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-3 rounded-xl border border-brand-500/30 bg-brand-500/10 px-4 py-3">
      <p className="flex items-start gap-2.5 text-[13.5px] text-text-primary">
        <Ticket className="mt-0.5 size-4 shrink-0" aria-hidden />
        <span>
          Registering the walk-in on token <strong className="font-mono">{entry.token.tokenCode}</strong>.{" "}
          {entry.intake?.toPharmacy
            ? "They came to collect medicine: once registered they move to the pharmacy queue with a new P ticket."
            : `They keep this ticket and their place, and join the ${laneName(entry, streams.label)} queue once registered.`}
        </span>
      </p>
      {owner && (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-warning-500/40 bg-warning-50 px-3 py-2.5">
          <p className="flex items-start gap-2 text-[13px] text-warning-600">
            <CircleAlert className="mt-0.5 size-4 shrink-0" aria-hidden />
            ID {idNumber} is already registered to {owner.firstName} {owner.lastName} ({owner.mpiNumber}).
          </p>
          <Button
            variant="secondary"
            size="md"
            icon={<Link2 className="size-4" aria-hidden />}
            loading={link.isPending}
            onClick={() => link.mutate(owner.id)}
          >
            Link token to {owner.firstName}
          </Button>
        </div>
      )}
      {link.isError && (
        <p className="text-[13px] text-critical-600">
          {link.error instanceof ApiError ? link.error.message : "Couldn't link the token. Try again."}
        </p>
      )}
    </div>
  );
}

// The token side of a successful registration: shown on the "Patient
// registered" screen while (and after) the new patient is linked to the token.
export function TokenLinkStatus({
  tokenCode,
  mutation,
  onRetry,
}: {
  tokenCode: string;
  mutation: UseMutationResult<QueueEntry, Error, string>;
  onRetry: () => void;
}) {
  const streams = useServiceStreams();
  if (mutation.isPending) {
    return (
      <p className="flex items-center gap-1.5 text-[13px] text-text-secondary">
        <Loader2 className="size-3.5 animate-spin" aria-hidden />
        Moving token {tokenCode} into the queue…
      </p>
    );
  }
  if (mutation.isError) {
    return (
      <div className="flex flex-col items-center gap-2">
        <p className="flex items-center gap-1.5 text-[13px] text-critical-600">
          <CircleAlert className="size-3.5 shrink-0" aria-hidden />
          {mutation.error instanceof ApiError ? mutation.error.message : `Couldn't link token ${tokenCode}.`}
        </p>
        <Button variant="secondary" size="md" onClick={onRetry}>
          Try again
        </Button>
      </div>
    );
  }
  if (mutation.isSuccess) {
    const moved = mutation.data.token.tokenCode !== tokenCode;
    return (
      <div className="flex flex-col items-center gap-2">
        <p className="flex items-center gap-1.5 text-[13px] text-text-accent">
          <CheckCircle2 className="size-3.5" aria-hidden />
          {moved
            ? `Now token ${mutation.data.token.tokenCode} in the ${laneName(mutation.data, streams.label)} queue — give them the new ticket.`
            : `Token ${tokenCode} is now waiting in the ${laneName(mutation.data, streams.label)} queue.`}
        </p>
        {moved && (
          <Button
            variant="secondary"
            size="md"
            icon={<Printer className="size-4" aria-hidden />}
            onClick={() => void printQueueTicket(mutation.data.token.id).catch(() => undefined)}
          >
            Print ticket {mutation.data.token.tokenCode}
          </Button>
        )}
      </div>
    );
  }
  return null;
}
