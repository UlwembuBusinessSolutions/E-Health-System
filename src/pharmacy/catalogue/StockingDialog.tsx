import { useState } from "react";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Modal } from "@/pharmacy/components/Modal";
import type { CatalogueRow, StockingDetails } from "@/shared/api/pharmacyCatalogue";
import { LookupField } from "./LookupField";
import type { CatalogueLookupsApi } from "./useCatalogueLookups";

interface StockingDialogProps {
  row: CatalogueRow | null;
  facilityName: string;
  lookups: CatalogueLookupsApi;
  saving: boolean;
  onCancel: () => void;
  onConfirm: (details: StockingDetails) => void;
}

// Tshwane will not switch a product on for a clinic until its minimum,
// maximum, bin and group are known; this asks for whichever are missing.
export function StockingDialog({ row, facilityName, lookups, saving, onCancel, onConfirm }: StockingDialogProps) {
  const [minimum, setMinimum] = useState("");
  const [maximum, setMaximum] = useState("");
  const [binLocationId, setBinLocationId] = useState("");
  const [group1Id, setGroup1Id] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [shownFor, setShownFor] = useState<string | null>(null);

  // Start from the row's own values each time the dialog opens.
  if (!row && shownFor !== null) setShownFor(null);
  if (row && row.id !== shownFor) {
    setShownFor(row.id);
    setMinimum(row.minimum === null ? "" : String(row.minimum));
    setMaximum(row.maximum === null ? "" : String(row.maximum));
    setBinLocationId(lookups.items("BIN_LOCATION").find((b) => b.label === row.binLocation)?.id ?? "");
    setGroup1Id("");
    setError(null);
  }

  const whole = (value: string) => /^\d+$/.test(value.trim()) && Number(value) <= 2_147_483_647;
  const needsGroup = !row?.group1;

  function confirm() {
    if (!whole(minimum) || !whole(maximum)) return setError("Enter the minimum and maximum as whole numbers.");
    if (Number(minimum) > Number(maximum)) return setError("The maximum cannot be less than the minimum.");
    if (!binLocationId) return setError("Choose a bin location.");
    if (needsGroup && !group1Id) return setError("Choose Group 1.");
    setError(null);
    onConfirm({ minimum: Number(minimum), maximum: Number(maximum), binLocationId, group1Id: needsGroup ? group1Id : null });
  }

  return (
    <Modal
      open={row !== null}
      title={`Stock at ${facilityName}`}
      description={row ? `${row.description} needs these before this clinic can stock it.` : undefined}
      onClose={onCancel}
      dismissible={!saving}
      footer={
        <>
          <Button variant="secondary" onClick={onCancel} disabled={saving}>Cancel</Button>
          <Button onClick={confirm} loading={saving}>Stock it here</Button>
        </>
      }
    >
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <Input label="Minimum" required inputMode="numeric" value={minimum} onChange={(e) => setMinimum(e.target.value)} />
        <Input label="Maximum" required inputMode="numeric" value={maximum} onChange={(e) => setMaximum(e.target.value)} />
        <div className="sm:col-span-2">
          <LookupField list="BIN_LOCATION" label="Bin location" value={binLocationId} onChange={setBinLocationId} lookups={lookups} />
        </div>
        {needsGroup && (
          <div className="sm:col-span-2">
            <LookupField list="GROUP_1" label="Group 1" value={group1Id} onChange={setGroup1Id} lookups={lookups} />
          </div>
        )}
      </div>
      {error && <p role="alert" className="mt-3 text-[13.5px] text-danger-600">{error}</p>}
    </Modal>
  );
}
