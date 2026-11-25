import { useState, type FormEvent } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Check, Pencil, Plus, Rows3, X } from "lucide-react";
import {
  createServiceStream,
  createSubStream,
  listServiceStreams,
  updateServiceStream,
  updateSubStream,
  type ServiceStreamInfo,
  type ServiceSubStream,
} from "@/shared/api/serviceStreams";
import { ApiError } from "@/shared/api/client";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { FormRow } from "@/shared/components/FormRow";
import { Input } from "@/shared/components/Input";
import { Switch } from "@/shared/components/Switch";
import { SERVICE_STREAMS_KEY } from "@/shared/lib/useServiceStreams";
import { ConsultationFormsButton } from "./ConsultationFormsPicker";

// Settings -> Streams: the queue streams reception chooses from (Add New
// Visit, the manual token desk, Start visit) and their sub-streams. A stream
// is switched off rather than deleted, so its old tickets and visits keep
// their name.

const errorText = (error: unknown, fallback: string) => (error instanceof ApiError ? error.message : fallback);

export function StreamsSettingsSection() {
  const query = useQuery({ queryKey: SERVICE_STREAMS_KEY, queryFn: listServiceStreams });
  const [editing, setEditing] = useState<ServiceStreamInfo | "new" | null>(null);
  const [notice, setNotice] = useState("");

  if (editing) {
    return (
      <StreamForm
        key={editing === "new" ? "new" : editing.code}
        stream={editing === "new" ? undefined : editing}
        takenLetters={(query.data ?? [])
          .filter((s) => s.active && (editing === "new" || s.code !== editing.code))
          .map((s) => s.ticketLetter)}
        onCancel={() => setEditing(null)}
        onSaved={(name) => {
          setNotice(`${name} saved.`);
          setEditing(null);
        }}
      />
    );
  }

  const streams = query.data ?? [];
  return (
    <div className="space-y-4">
      {notice && (
        <p role="status" className="rounded-lg bg-brand-50 p-3 text-[14px] text-brand-700">
          {notice}
        </p>
      )}
      <Card className="overflow-hidden">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border-subtle p-5">
          <div>
            <h3 className="font-semibold text-text-primary">Streams and sub-streams</h3>
            <p className="mt-1 max-w-xl text-[13px] text-text-secondary">
              Each stream has its own queue and ticket letter (A004). Renaming a stream or changing its letter only
              changes new tickets; tickets already issued keep theirs.
            </p>
          </div>
          <Button
            icon={<Plus className="size-4" aria-hidden />}
            onClick={() => {
              setNotice("");
              setEditing("new");
            }}
          >
            Add stream
          </Button>
        </div>
        {query.isPending ? (
          <p role="status" className="p-6 text-text-secondary">
            Loading streams…
          </p>
        ) : query.isError ? (
          <div role="alert" className="space-y-3 p-6">
            <p>Streams could not be loaded.</p>
            <Button variant="secondary" loading={query.isFetching} onClick={() => void query.refetch()}>
              Retry
            </Button>
          </div>
        ) : (
          <ul className="divide-y divide-border-subtle">
            {streams.map((stream) => (
              <StreamRow
                key={stream.code}
                stream={stream}
                onEdit={() => {
                  setNotice("");
                  setEditing(stream);
                }}
              />
            ))}
          </ul>
        )}
        <p className="border-t border-border-subtle px-5 py-3 text-[12px] text-text-secondary">
          {streams.filter((s) => s.active).length} of {streams.length} streams switched on
        </p>
      </Card>
    </div>
  );
}

function LetterBadge({ stream, size = "md" }: { stream: Pick<ServiceStreamInfo, "ticketLetter" | "colour" | "active">; size?: "md" | "lg" }) {
  return (
    <span
      aria-hidden
      className={`flex shrink-0 items-center justify-center rounded-xl font-mono font-bold text-white ${size === "lg" ? "size-12 text-[22px]" : "size-10 text-[17px]"} ${stream.active ? "" : "opacity-45"}`}
      style={{ backgroundColor: stream.colour }}
    >
      {stream.ticketLetter}
    </span>
  );
}

function StreamRow({ stream, onEdit }: { stream: ServiceStreamInfo; onEdit: () => void }) {
  const [adding, setAdding] = useState(false);
  const activeSubs = stream.subStreams.filter((s) => s.active).length;
  return (
    <li className="p-5" data-stream={stream.code}>
      <div className="flex items-start gap-3">
        <LetterBadge stream={stream} />
        <div className="min-w-0 flex-1">
          <h4 className="flex flex-wrap items-center gap-2 break-words text-[15px] font-semibold text-text-primary">
            {stream.name}
            {!stream.active && (
              <span className="rounded-full bg-surface-sunken px-2 py-0.5 text-[11px] font-semibold text-text-secondary">
                Switched off
              </span>
            )}
          </h4>
          <p className="mt-1 break-words text-[12.5px] text-text-secondary">
            Tickets {stream.ticketLetter}001, {stream.ticketLetter}002…
            {stream.description ? ` · ${stream.description}` : ""}
            {` · ${activeSubs} sub-stream${activeSubs === 1 ? "" : "s"}`}
          </p>
        </div>
        <Button variant="ghost" aria-label={`Edit ${stream.name}`} icon={<Pencil className="size-4" aria-hidden />} onClick={onEdit}>
          Edit
        </Button>
      </div>
      <div className="mt-4 rounded-xl border border-border-subtle bg-surface-sunken/40 p-3 sm:ml-[52px]">
        {stream.subStreams.length === 0 && !adding && (
          <div className="flex flex-wrap items-center gap-2 px-1">
            <p className="flex-1 text-[13px] text-text-secondary">No sub-streams: visits in this stream don't choose one.</p>
            <ConsultationFormsButton streamCode={stream.code} subStreamId={null} name={stream.name} />
          </div>
        )}
        {stream.subStreams.length > 0 && (
          <ul className="flex flex-col gap-1" aria-label={`${stream.name} sub-streams`}>
            {stream.subStreams.map((sub) => (
              <SubStreamRow key={sub.id} stream={stream} subStream={sub} />
            ))}
          </ul>
        )}
        {adding ? (
          <SubStreamForm stream={stream} onDone={() => setAdding(false)} />
        ) : (
          <button
            type="button"
            onClick={() => setAdding(true)}
            className="mt-2 inline-flex items-center gap-1.5 rounded-lg px-2 py-1.5 text-[13px] font-medium text-brand-600 hover:bg-brand-50 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
          >
            <Plus className="size-4" aria-hidden />
            Add sub-stream to {stream.name}
          </button>
        )}
      </div>
    </li>
  );
}

function SubStreamRow({ stream, subStream }: { stream: ServiceStreamInfo; subStream: ServiceSubStream }) {
  const client = useQueryClient();
  const [renaming, setRenaming] = useState(false);
  const [name, setName] = useState(subStream.name);
  const [error, setError] = useState("");
  const mutation = useMutation({
    mutationFn: (payload: { name: string; active: boolean }) => updateSubStream(stream.code, subStream.id, payload),
    onSuccess: () => {
      setError("");
      setRenaming(false);
      void client.invalidateQueries({ queryKey: SERVICE_STREAMS_KEY });
    },
    onError: (e) => setError(errorText(e, "Could not save the sub-stream.")),
  });
  return (
    <li className="rounded-lg px-1 py-1">
      <div className="flex flex-wrap items-center gap-2">
        {renaming ? (
          <form
            className="flex flex-1 flex-wrap items-end gap-2"
            onSubmit={(event: FormEvent) => {
              event.preventDefault();
              mutation.mutate({ name, active: subStream.active });
            }}
          >
            <div className="min-w-[200px] flex-1">
              <Input label={`Rename ${subStream.name}`} value={name} maxLength={100} autoFocus onChange={(e) => setName(e.target.value)} />
            </div>
            <Button type="submit" loading={mutation.isPending} icon={<Check className="size-4" aria-hidden />}>
              Save
            </Button>
            <Button
              type="button"
              variant="ghost"
              icon={<X className="size-4" aria-hidden />}
              onClick={() => {
                setRenaming(false);
                setName(subStream.name);
                setError("");
              }}
            >
              Cancel
            </Button>
          </form>
        ) : (
          <>
            <span className={`flex-1 text-[13.5px] ${subStream.active ? "text-text-primary" : "text-text-secondary line-through"}`}>
              {subStream.name}
            </span>
            <ConsultationFormsButton streamCode={stream.code} subStreamId={subStream.id} name={subStream.name} />
            <button
              type="button"
              aria-label={`Rename ${subStream.name}`}
              onClick={() => setRenaming(true)}
              className="rounded-md p-1.5 text-text-secondary hover:bg-surface-raised hover:text-text-primary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
            >
              <Pencil className="size-3.5" aria-hidden />
            </button>
            <Switch
              label={`${subStream.name} switched on`}
              checked={subStream.active}
              disabled={mutation.isPending}
              onChange={(active) => mutation.mutate({ name: subStream.name, active })}
            />
          </>
        )}
      </div>
      {error && (
        <p role="alert" className="mt-1 text-[12.5px] text-danger-600">
          {error}
        </p>
      )}
    </li>
  );
}

function SubStreamForm({ stream, onDone }: { stream: ServiceStreamInfo; onDone: () => void }) {
  const client = useQueryClient();
  const [name, setName] = useState("");
  const [error, setError] = useState("");
  const mutation = useMutation({
    mutationFn: () => createSubStream(stream.code, { name }),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: SERVICE_STREAMS_KEY });
      setName("");
      setError("");
      onDone();
    },
    onError: (e) => setError(errorText(e, "Could not add the sub-stream.")),
  });
  return (
    <form
      className="mt-2 flex flex-wrap items-end gap-2"
      onSubmit={(event) => {
        event.preventDefault();
        if (!name.trim()) {
          setError("Enter the sub-stream's name.");
          return;
        }
        mutation.mutate();
      }}
    >
      <div className="min-w-[220px] flex-1">
        <Input
          label={`New sub-stream for ${stream.name}`}
          placeholder="e.g. Kidney disease"
          value={name}
          maxLength={100}
          autoFocus
          error={error || undefined}
          onChange={(e) => setName(e.target.value)}
        />
      </div>
      <Button type="submit" loading={mutation.isPending} icon={<Plus className="size-4" aria-hidden />}>
        Add
      </Button>
      <Button type="button" variant="ghost" onClick={onDone}>
        Cancel
      </Button>
    </form>
  );
}

const SWATCHES = ["#2563EB", "#7C3AED", "#DB2777", "#059669", "#D97706", "#DC2626", "#0891B2", "#4B5563"];

function StreamForm({
  stream,
  takenLetters,
  onCancel,
  onSaved,
}: {
  stream?: ServiceStreamInfo;
  takenLetters: string[];
  onCancel: () => void;
  onSaved: (name: string) => void;
}) {
  const client = useQueryClient();
  const [name, setName] = useState(stream?.name ?? "");
  const [description, setDescription] = useState(stream?.description ?? "");
  const [letter, setLetter] = useState(stream?.ticketLetter ?? "");
  const [colour, setColour] = useState(stream?.colour ?? SWATCHES[0]);
  const [active, setActive] = useState(stream?.active ?? true);
  const [errors, setErrors] = useState<{ name?: string; letter?: string; form?: string }>({});
  const mutation = useMutation({
    mutationFn: async () => {
      const payload = { name: name.trim(), description: description.trim() || null, ticketLetter: letter, colour, active };
      if (stream) await updateServiceStream(stream.code, payload);
      else await createServiceStream(payload);
    },
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: SERVICE_STREAMS_KEY });
      onSaved(name.trim());
    },
    onError: (e) => setErrors({ form: errorText(e, "Could not save the stream. Please try again.") }),
  });

  function submit(event: FormEvent) {
    event.preventDefault();
    const next: typeof errors = {};
    if (!name.trim()) next.name = "Enter the stream's name.";
    if (!/^[A-Z]$/.test(letter)) next.letter = "One letter, A to Z.";
    else if (letter === "P") next.letter = "P is the pharmacy's letter.";
    else if (active && takenLetters.includes(letter)) next.letter = "Another stream already prints this letter.";
    setErrors(next);
    if (Object.keys(next).length === 0) mutation.mutate();
  }

  return (
    <Card className="p-5 sm:p-6">
      <div className="mb-5 flex items-start gap-4">
        <LetterBadge stream={{ ticketLetter: letter || "?", colour, active }} size="lg" />
        <div>
          <h3 className="text-[17px] font-semibold text-text-primary">{stream ? `Edit ${stream.name}` : "Add stream"}</h3>
          <p className="mt-1 text-[13px] text-text-secondary">
            {stream
              ? "Visits and tickets already in this stream stay linked to it."
              : "A new queue reception can send patients to, with its own ticket letter."}
          </p>
        </div>
      </div>
      <form noValidate onSubmit={submit} className="space-y-5">
        {errors.form && (
          <p role="alert" className="rounded-lg bg-danger-50 p-3 text-[14px] text-danger-600">
            {errors.form}
          </p>
        )}
        <fieldset disabled={mutation.isPending} className="min-w-0 space-y-4">
          <FormRow>
            <Input label="Stream name" required maxLength={80} autoFocus value={name} error={errors.name} onChange={(e) => setName(e.target.value)} />
            <Input
              label="Ticket letter"
              required
              maxLength={1}
              value={letter}
              hint={takenLetters.length ? `In use: ${[...takenLetters].sort().join(", ")} and P (pharmacy)` : undefined}
              error={errors.letter}
              onChange={(e) => setLetter(e.target.value.toUpperCase().replace(/[^A-Z]/g, ""))}
              className="font-mono uppercase"
            />
          </FormRow>
          <Input
            label="Short description"
            maxLength={120}
            placeholder="e.g. Long-term conditions"
            hint="Shown under the stream when reception chooses it."
            value={description}
            onChange={(e) => setDescription(e.target.value)}
          />
          <div>
            <p id="stream-colour-label" className="mb-2 text-[13px] font-medium text-text-primary">
              Colour
            </p>
            <div role="radiogroup" aria-labelledby="stream-colour-label" className="flex flex-wrap items-center gap-2">
              {SWATCHES.map((swatch) => (
                <button
                  key={swatch}
                  type="button"
                  role="radio"
                  aria-checked={colour.toUpperCase() === swatch}
                  aria-label={swatch}
                  onClick={() => setColour(swatch)}
                  className={`size-8 rounded-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400 focus-visible:ring-offset-2 ${colour.toUpperCase() === swatch ? "ring-2 ring-text-primary ring-offset-2 ring-offset-surface" : ""}`}
                  style={{ backgroundColor: swatch }}
                />
              ))}
              <label className="ml-1 inline-flex items-center gap-2 text-[13px] text-text-secondary">
                Other
                <input
                  type="color"
                  value={colour}
                  onChange={(e) => setColour(e.target.value.toUpperCase())}
                  className="h-8 w-10 cursor-pointer rounded border border-border-strong bg-surface"
                />
              </label>
            </div>
          </div>
          {stream && (
            <div className="flex items-center justify-between gap-4 rounded-xl border border-border-subtle p-4">
              <div>
                <p className="text-[14px] font-medium text-text-primary">Switched on</p>
                <p className="mt-0.5 text-[12.5px] text-text-secondary">
                  When off, the stream isn't offered for new visits or tickets. Tickets already waiting can still be called.
                </p>
              </div>
              <Switch label="Stream switched on" checked={active} onChange={setActive} />
            </div>
          )}
        </fieldset>
        <div className="flex flex-wrap items-center justify-between gap-3 border-t border-border-subtle pt-4">
          <Button variant="secondary" type="button" disabled={mutation.isPending} onClick={onCancel}>
            Cancel
          </Button>
          <Button type="submit" loading={mutation.isPending} icon={stream ? undefined : <Rows3 className="size-4" aria-hidden />}>
            {stream ? "Save stream" : "Create stream"}
          </Button>
        </div>
      </form>
    </Card>
  );
}
