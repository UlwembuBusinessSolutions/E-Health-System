import { useRef, useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { CheckCircle2, FileSpreadsheet, Upload } from "lucide-react";
import { Button } from "@/shared/components/Button";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { Modal } from "@/pharmacy/components/Modal";
import { parseCsv } from "@/pharmacy/lib/csv";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { readFirstSheet, type SheetRow } from "@/pharmacy/lib/xlsx";
import { importMasterList, type MasterListImportResult } from "@/shared/api/pharmacyCatalogue";

interface ImportMasterListDialogProps {
  open: boolean;
  facilityId: string;
  facilityName: string;
  onClose: () => void;
}

interface SheetPreview {
  fileName: string;
  rows: Array<Record<string, string>>;
  /** Each row's number in the file, so problems point at the right line. */
  rowNumbers: number[];
  columns: string[];
}

// The columns the server reads (it ignores case, spaces and punctuation).
// Only ICN and the description are required; the rest fill in what they can.
const KNOWN_COLUMNS = [
  "ICN", "I_Description", "NSN", "ECN", "Contract", "Strength", "Route/Mode of administration", "Direction",
  "Barcode for Unit Pack", "Brand Name", "Pack Size", "Pack Size Unit", "Unit", "Dosage Form", "Price", "Lead Time",
  "Institution", "VEN", "Group1", "Group2", "ATC", "Order Type", "Product Type", "Schedule", "EML Status", "Min", "Max",
  "Safety Stock",
];
const key = (header: string) => header.toLowerCase().replace(/[^a-z0-9]/g, "");
const KNOWN_KEYS = new Set([...KNOWN_COLUMNS.map(key), "description", "genericname", "tradename", "barcode", "form", "packtype", "route", "moq"]);

async function readSheet(file: File): Promise<SheetPreview> {
  const table: SheetRow[] = /\.xlsx$/i.test(file.name)
    ? await readFirstSheet(file)
    : parseCsv(await file.text()).map((cells, index) => ({ rowNumber: index + 1, cells }));
  const headerIndex = table.findIndex((row) => row.cells.some((cell) => key(cell) === "icn"));
  if (headerIndex < 0) throw new Error("No column named ICN was found. The row with the column names must include ICN.");
  const headers = table[headerIndex].cells.map((h) => h.trim());
  const body = table.slice(headerIndex + 1).filter((row) => row.cells.some((cell) => cell.trim() !== ""));
  const rows = body.map((row) => Object.fromEntries(headers.map((h, i) => [h, (row.cells[i] ?? "").trim()]).filter(([h]) => h)));
  return { fileName: file.name, rows, rowNumbers: body.map((row) => row.rowNumber), columns: headers.filter(Boolean) };
}

// Loads the master product list (Excel or CSV) into the catalogue for one
// clinic. New ICNs are added, known ones updated; list values the sheet uses
// that a dropdown lacks are added to that list.
export function ImportMasterListDialog({ open, facilityId, facilityName, onClose }: ImportMasterListDialogProps) {
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const inputRef = useRef<HTMLInputElement>(null);
  const [preview, setPreview] = useState<SheetPreview | null>(null);
  const [readError, setReadError] = useState<string | null>(null);
  const [reading, setReading] = useState(false);
  const [result, setResult] = useState<MasterListImportResult | null>(null);

  const run = useMutation({
    mutationFn: () => importMasterList(facilityId, preview!.rows, preview!.rowNumbers),
    onSuccess: async (outcome) => {
      setResult(outcome);
      await queryClient.invalidateQueries({ queryKey: pharmacyKeys.catalogue.all });
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.stock.all });
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.products.all });
    },
    onError: (error) => showToast(describeError(error), "error"),
  });

  async function choose(file: File | undefined) {
    if (!file) return;
    setReadError(null);
    setPreview(null);
    setResult(null);
    setReading(true);
    try {
      const sheet = await readSheet(file);
      if (sheet.rows.length === 0) throw new Error("The file has column names but no product rows.");
      setPreview(sheet);
    } catch (error) {
      setReadError(error instanceof Error ? error.message : "The file could not be read.");
    } finally {
      setReading(false);
      if (inputRef.current) inputRef.current.value = "";
    }
  }

  function close() {
    setPreview(null);
    setReadError(null);
    setResult(null);
    onClose();
  }

  const used = preview?.columns.filter((c) => KNOWN_KEYS.has(key(c))) ?? [];
  const ignored = preview?.columns.filter((c) => !KNOWN_KEYS.has(key(c))) ?? [];

  return (
    <Modal
      open={open}
      size="lg"
      title="Import the master product list"
      description={`Products are matched on their ICN: new ones are added and stocked at ${facilityName}, known ones are updated. Blank cells keep what is already on file.`}
      onClose={close}
      dismissible={!run.isPending}
      footer={
        result ? (
          <Button onClick={close}>Done</Button>
        ) : (
          <>
            <Button variant="secondary" onClick={close} disabled={run.isPending}>Cancel</Button>
            <Button
              icon={<Upload className="size-4" aria-hidden />}
              disabled={!preview || !facilityId}
              loading={run.isPending}
              onClick={() => run.mutate()}
            >
              {preview ? `Import ${preview.rows.length} products` : "Import"}
            </Button>
          </>
        )
      }
    >
      {result ? (
        <div className="space-y-4">
          <div className="flex items-start gap-3 rounded-lg bg-success-50 px-4 py-3 text-success-600">
            <CheckCircle2 className="mt-0.5 size-5 shrink-0" aria-hidden />
            <p className="text-[14px]">
              {result.created} added, {result.updated} updated
              {result.skipped > 0 && `, ${result.skipped} skipped`}.
              {result.listItemsAdded > 0 && ` ${result.listItemsAdded} new choices were added to the dropdown lists.`}
            </p>
          </div>
          {result.problems.length > 0 && (
            <div>
              <h3 className="mb-2 text-[13.5px] font-semibold text-text-primary">Rows not imported</h3>
              <ul className="max-h-60 divide-y divide-border-subtle overflow-auto rounded-lg border border-border-subtle text-[13.5px]">
                {result.problems.map((p) => (
                  <li key={`${p.rowNumber}-${p.icn}`} className="flex gap-3 px-3.5 py-2">
                    <span className="w-16 shrink-0 font-mono text-text-secondary">Row {p.rowNumber}</span>
                    <span className="w-24 shrink-0 font-mono">{p.icn ?? "—"}</span>
                    <span className="text-text-secondary">{p.message}</span>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </div>
      ) : (
        <div className="space-y-4">
          <label className="flex cursor-pointer flex-col items-center gap-2 rounded-xl border-2 border-dashed border-border-strong px-6 py-8 text-center hover:bg-surface-sunken focus-within:ring-2 focus-within:ring-brand-400">
            <FileSpreadsheet className="size-8 text-text-secondary" aria-hidden />
            <span className="text-[14px] font-semibold text-text-primary">{reading ? "Reading the file…" : "Choose an Excel (.xlsx) or CSV file"}</span>
            <span className="text-[13px] text-text-secondary">The first row holds the column names, as in the COT master product list.</span>
            <input
              ref={inputRef}
              type="file"
              accept=".xlsx,.csv,text/csv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
              className="sr-only"
              onChange={(e) => void choose(e.target.files?.[0])}
            />
          </label>
          {readError && <p role="alert" className="text-[13.5px] text-danger-600">{readError}</p>}
          {preview && (
            <div className="rounded-lg border border-border-subtle p-4 text-[13.5px]">
              <p className="font-semibold text-text-primary">
                {preview.fileName}: {preview.rows.length} products
              </p>
              <p className="mt-2 text-text-secondary">
                <span className="font-medium text-text-primary">Read:</span> {used.join(", ")}
              </p>
              {ignored.length > 0 && (
                <p className="mt-1 text-text-secondary">
                  <span className="font-medium text-text-primary">Not used:</span> {ignored.join(", ")}
                </p>
              )}
            </div>
          )}
        </div>
      )}
    </Modal>
  );
}
