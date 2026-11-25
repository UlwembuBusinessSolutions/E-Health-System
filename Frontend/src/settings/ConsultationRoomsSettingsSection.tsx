import { useState, type FormEvent } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Building2, Check, DoorOpen, Pencil, Plus, X } from "lucide-react";
import {
  consultationRoomsKey,
  createConsultationRoom,
  listConsultationRooms,
  updateConsultationRoom,
  type ConsultationRoom,
} from "@/shared/api/consultationRooms";
import { getManagedFacilities, type FacilityDetails } from "@/shared/api/facilities";
import { ApiError } from "@/shared/api/client";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { Switch } from "@/shared/components/Switch";

// Settings -> Consultation rooms: each clinic's rooms. On Add New Visit, a
// patient sent straight to consultation is given one of their clinic's rooms.
// A room is switched off rather than deleted, so visits keep their room.

const errorText = (error: unknown, fallback: string) => (error instanceof ApiError ? error.message : fallback);
const ALL_ROOMS_KEY = consultationRoomsKey();

export function ConsultationRoomsSettingsSection() {
  const facilitiesQuery = useQuery({ queryKey: ["organization", "managed-facilities"], queryFn: getManagedFacilities });
  const roomsQuery = useQuery({ queryKey: [...ALL_ROOMS_KEY, "with-inactive"], queryFn: () => listConsultationRooms(undefined, true) });
  const clinics = (facilitiesQuery.data ?? [])
    .filter((f) => f.type === "CLINIC" || f.type === "HOSPITAL")
    .sort((a, b) => a.name.localeCompare(b.name));
  const rooms = roomsQuery.data ?? [];

  if (facilitiesQuery.isPending || roomsQuery.isPending) {
    return (
      <Card className="p-6">
        <p role="status" className="text-text-secondary">
          Loading consultation rooms…
        </p>
      </Card>
    );
  }
  if (facilitiesQuery.isError || roomsQuery.isError) {
    return (
      <Card className="space-y-3 p-6" role="alert">
        <p>Consultation rooms could not be loaded.</p>
        <Button
          variant="secondary"
          onClick={() => {
            void facilitiesQuery.refetch();
            void roomsQuery.refetch();
          }}
        >
          Retry
        </Button>
      </Card>
    );
  }
  if (clinics.length === 0) {
    return (
      <Card className="p-6 text-center">
        <Building2 className="mx-auto mb-3 size-8 text-text-secondary" aria-hidden />
        <p className="font-medium text-text-primary">No clinics yet</p>
        <p className="mt-1 text-[13px] text-text-secondary">Add a clinic or hospital under Facilities first.</p>
      </Card>
    );
  }
  return (
    <div className="space-y-4">
      {clinics.map((clinic) => (
        <ClinicRooms key={clinic.id} clinic={clinic} rooms={rooms.filter((r) => r.facilityId === clinic.id)} />
      ))}
    </div>
  );
}

function useInvalidateRooms() {
  const client = useQueryClient();
  return () => void client.invalidateQueries({ queryKey: ["consultation-rooms"] });
}

function ClinicRooms({ clinic, rooms }: { clinic: FacilityDetails; rooms: ConsultationRoom[] }) {
  const [adding, setAdding] = useState(false);
  const active = rooms.filter((r) => r.active).length;
  return (
    <Card className="overflow-hidden" data-clinic={clinic.name}>
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border-subtle p-5">
        <div className="flex items-center gap-3">
          <span className="flex size-10 shrink-0 items-center justify-center rounded-xl bg-brand-50 text-brand-600">
            <Building2 className="size-5" aria-hidden />
          </span>
          <div>
            <h3 className="font-semibold text-text-primary">{clinic.name}</h3>
            <p className="text-[12.5px] text-text-secondary">
              {active === 0 ? "No rooms in use" : `${active} room${active === 1 ? "" : "s"} in use`}
              {rooms.length > active ? ` · ${rooms.length - active} switched off` : ""}
              {!clinic.active ? " · clinic inactive" : ""}
            </p>
          </div>
        </div>
        {!adding && (
          <Button icon={<Plus className="size-4" aria-hidden />} onClick={() => setAdding(true)}>
            Add room
          </Button>
        )}
      </div>
      <div className="p-3">
        {rooms.length === 0 && !adding && (
          <p className="px-2 py-3 text-[13px] text-text-secondary">
            No consultation rooms yet. Patients sent straight to consultation at {clinic.name} need one.
          </p>
        )}
        {rooms.length > 0 && (
          <ul className="flex flex-col divide-y divide-border-subtle" aria-label={`${clinic.name} consultation rooms`}>
            {rooms.map((room) => (
              <RoomRow key={room.id} room={room} />
            ))}
          </ul>
        )}
        {adding && <AddRoomForm clinic={clinic} onDone={() => setAdding(false)} />}
      </div>
    </Card>
  );
}

function RoomRow({ room }: { room: ConsultationRoom }) {
  const invalidate = useInvalidateRooms();
  const [editing, setEditing] = useState(false);
  const [name, setName] = useState(room.name);
  const [description, setDescription] = useState(room.description ?? "");
  const [error, setError] = useState("");
  const mutation = useMutation({
    mutationFn: (payload: { name: string; description: string | null; active: boolean }) =>
      updateConsultationRoom(room.id, payload),
    onSuccess: () => {
      setError("");
      setEditing(false);
      invalidate();
    },
    onError: (e) => setError(errorText(e, "Could not save the room.")),
  });

  if (editing) {
    return (
      <li className="px-2 py-3">
        <form
          className="flex flex-wrap items-end gap-2"
          onSubmit={(event: FormEvent) => {
            event.preventDefault();
            mutation.mutate({ name, description: description.trim() || null, active: room.active });
          }}
        >
          <div className="min-w-[180px] flex-1">
            <Input label="Room name" value={name} maxLength={80} autoFocus onChange={(e) => setName(e.target.value)} />
          </div>
          <div className="min-w-[220px] flex-[2]">
            <Input label="Description" value={description} maxLength={200} onChange={(e) => setDescription(e.target.value)} />
          </div>
          <Button type="submit" loading={mutation.isPending} icon={<Check className="size-4" aria-hidden />}>
            Save
          </Button>
          <Button
            type="button"
            variant="ghost"
            icon={<X className="size-4" aria-hidden />}
            onClick={() => {
              setEditing(false);
              setName(room.name);
              setDescription(room.description ?? "");
              setError("");
            }}
          >
            Cancel
          </Button>
        </form>
        {error && (
          <p role="alert" className="mt-1 text-[12.5px] text-danger-600">
            {error}
          </p>
        )}
      </li>
    );
  }
  return (
    <li className="flex flex-wrap items-center gap-3 px-2 py-3">
      <DoorOpen className={`size-4 shrink-0 ${room.active ? "text-brand-600" : "text-text-secondary"}`} aria-hidden />
      <span className="min-w-0 flex-1">
        <span className={`block text-[14px] font-medium ${room.active ? "text-text-primary" : "text-text-secondary line-through"}`}>
          {room.name}
        </span>
        {room.description && <span className="block text-[12.5px] text-text-secondary">{room.description}</span>}
      </span>
      <button
        type="button"
        aria-label={`Edit ${room.name}`}
        onClick={() => setEditing(true)}
        className="rounded-md p-1.5 text-text-secondary hover:bg-surface-sunken hover:text-text-primary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
      >
        <Pencil className="size-4" aria-hidden />
      </button>
      <Switch
        label={`${room.name} in use`}
        checked={room.active}
        disabled={mutation.isPending}
        onChange={(active) => mutation.mutate({ name: room.name, description: room.description, active })}
      />
      {error && (
        <p role="alert" className="w-full text-[12.5px] text-danger-600">
          {error}
        </p>
      )}
    </li>
  );
}

function AddRoomForm({ clinic, onDone }: { clinic: FacilityDetails; onDone: () => void }) {
  const invalidate = useInvalidateRooms();
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [error, setError] = useState("");
  const mutation = useMutation({
    mutationFn: () => createConsultationRoom({ facilityId: clinic.id, name, description: description.trim() || null }),
    onSuccess: () => {
      invalidate();
      setName("");
      setDescription("");
      setError("");
      onDone();
    },
    onError: (e) => setError(errorText(e, "Could not add the room.")),
  });
  return (
    <form
      className="mt-2 flex flex-wrap items-end gap-2 rounded-xl bg-surface-sunken/50 p-3"
      onSubmit={(event) => {
        event.preventDefault();
        if (!name.trim()) {
          setError("Enter the room's name.");
          return;
        }
        mutation.mutate();
      }}
    >
      <div className="min-w-[180px] flex-1">
        <Input
          label={`New room at ${clinic.name}`}
          placeholder="e.g. Consulting Room 4"
          value={name}
          maxLength={80}
          autoFocus
          error={error || undefined}
          onChange={(e) => setName(e.target.value)}
        />
      </div>
      <div className="min-w-[220px] flex-[2]">
        <Input
          label="Description (optional)"
          placeholder="e.g. Ground floor, next to the vitals room"
          value={description}
          maxLength={200}
          onChange={(e) => setDescription(e.target.value)}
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
