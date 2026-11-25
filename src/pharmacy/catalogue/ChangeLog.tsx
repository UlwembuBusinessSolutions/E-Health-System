import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { History } from "lucide-react";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { formatDateTime } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { getProductChanges, type ProductChange } from "@/shared/api/pharmacyCatalogue";
import { ABC_CLASSES, ORDER_TYPES, PRODUCT_TYPES, REORDER_STATUSES, STOCK_UNITS, VEN_CLASSES } from "./catalogueRules";

// Field names the audit trail uses, in words. Anything not listed is
// spelled out from its key ("packCost" -> "Pack cost").
const FIELDS: Record<string, string> = {
  name: "Description",
  ecn: "ECN",
  nsn: "NSN",
  moq: "MOQ",
  atc: "ATC code",
  ven: "VEN",
  abc: "ABC",
  group1: "Group 1",
  group2: "Group 2",
  form: "Dosage form",
  baseUnit: "Stock unit",
  markupPercent: "Markup %",
  vatExempt: "VAT exempt",
  emlStatus: "EML status",
  excludeGenericInDescription: "Leave generic name out of description",
  stockedAtClinic: "Stocked here",
  reorderThreshold: "Minimum",
  targetQuantity: "Maximum",
  storageInstructions: "Storage",
  preferredSupplierId: "Preferred supplier",
  leadTimeDays: "Lead time (days)",
  reviewPeriodDays: "Review period (days)",
  orderCycleDays: "Order cycle (days)",
  avgMonthlyConsumption: "Average monthly use",
  stdDeviation: "Standard deviation",
  serviceLevelZ: "Service level (z)",
};
// The stock product's entries use two keys differently from the catalogue's.
const STOCK_FIELDS: Record<string, string> = { category: "Stock category", packSize: "Units per pack" };
const STOCK_CATEGORIES: Record<string, string> = { MEDICINE: "Medicine", SUPPLY: "Supply", DEVICE: "Device" };

type Options = ReadonlyArray<{ value: string; label: string }>;
const VALUES: Record<string, Options> = {
  baseUnit: STOCK_UNITS,
  productType: PRODUCT_TYPES,
  orderType: ORDER_TYPES,
  ven: VEN_CLASSES,
  abc: ABC_CLASSES,
  reorderStatus: REORDER_STATUSES,
};

// Fields in the editor's order (the audit trail stores them sorted by name
// length, which reads as random).
const ORDER = [
  "name", "genericName", "strength", "form", "dosageForm", "tradeName", "extendedProperties",
  "excludeGenericInDescription", "ecn", "nsn", "financialCode", "barcode", "manufacturer",
  "packSize", "packType", "moq", "packCost", "markupPercent", "contract", "vatExempt", "breakPack",
  "route", "direction", "administrationUnit", "schedule", "storageTemperature", "storageConditions",
  "storageInstructions", "coldChain", "injectable", "paediatric", "pregnancy",
  "productType", "category", "orderType", "atc", "group1", "group2", "restriction", "formularyLevel",
  "emlStatus", "ven", "abc", "institution", "institutionFormulary", "reorderStatus", "noReorderAlerts",
  "baseUnit", "batchTracked", "expiryTracked", "serialTracked", "preferredSupplierId",
  "stockedAtClinic", "binLocation", "minimum", "reorderThreshold", "maximum", "targetQuantity",
  "safetyStock", "leadTimeDays", "reviewPeriodDays", "reorderPoint", "safetyFactor", "orderCycleDays",
  "autoReturn", "avgMonthlyConsumption", "stdDeviation", "serviceLevelZ",
];
const rank = (key: string) => (ORDER.indexOf(key) === -1 ? ORDER.length : ORDER.indexOf(key));

const STOCKED = "PRODUCT_STOCKED_AT_CLINIC";
const REMOVED = "PRODUCT_REMOVED_FROM_CLINIC";
// Entries that only name the product: their description is not a change.
const NAMING_ONLY = new Set([STOCKED, REMOVED, "PHARMACY_PRODUCT_ARCHIVED", "PHARMACY_PRODUCT_REACTIVATED"]);
// One save writes several entries within moments of each other.
const SAME_SAVE_MS = 3000;
const SHOWN_AT_FIRST = 8;

const spelledOut = (key: string) => key.replace(/([A-Z])/g, " $1").toLowerCase().replace(/^./, (c) => c.toUpperCase());

function show(key: string, value: unknown): string {
  if (value === null || value === undefined || value === "") return "—";
  if (value === true) return "Yes";
  if (value === false) return "No";
  if (Array.isArray(value)) return value.length ? value.join(", ") : "—";
  const text = String(value);
  if (key === "category") return STOCK_CATEGORIES[text] ?? text;
  return VALUES[key]?.find((o) => o.value === text)?.label ?? text;
}

const isEmpty = (value: unknown) =>
  value === null || value === undefined || value === "" || value === false || (Array.isArray(value) && value.length === 0);

interface Row {
  key: string;
  label: string;
  before?: string;
  after: string;
}

/** The entries one save wrote, shown as one card. */
interface Save {
  id: string;
  title: string;
  at: string;
  byName: string | null;
  clinic: string | null;
  rows: Row[];
}

function groupSaves(changes: ProductChange[]): ProductChange[][] {
  const groups: ProductChange[][] = [];
  for (const change of changes) {
    const group = groups[groups.length - 1];
    const first = group?.[0];
    const sameSave =
      first &&
      first.byName === change.byName &&
      Math.abs(Date.parse(first.at) - Date.parse(change.at)) <= SAME_SAVE_MS &&
      (!first.facilityName || !change.facilityName || first.facilityName === change.facilityName) &&
      // A product made inactive and active again in one go stays two cards.
      !group.some((c) => c.action === change.action);
    if (sameSave) group.push(change);
    else groups.push([change]);
  }
  return groups;
}

function toSave(entries: ProductChange[]): Save {
  const has = (action: string) => entries.some((e) => e.action === action);
  const clinic = entries.find((e) => e.facilityName)?.facilityName ?? null;
  const stocking = has(STOCKED) || has(REMOVED);
  const title = has("PHARMACY_PRODUCT_CREATED")
    ? "Product added"
    : has("PRODUCT_CATALOGUE_DETAILS_ADDED")
      ? "Catalogue details added"
      : has(STOCKED)
        ? `Stocked at ${clinic ?? "a clinic"}`
        : has(REMOVED)
          ? `Removed from ${clinic ?? "a clinic"}`
          : has("PHARMACY_PRODUCT_ARCHIVED")
            ? "Made inactive"
            : has("PHARMACY_PRODUCT_REACTIVATED")
              ? "Made active again"
              : "Product changed";

  // The catalogue's entries first: where the stock product repeats one of
  // their fields (generic name, schedule, ...), the catalogue's wording wins.
  const ordered = [...entries].sort((a, b) => Number(a.action.startsWith("PHARMACY_")) - Number(b.action.startsWith("PHARMACY_")));
  const rows: Row[] = [];
  const labels = new Set<string>();
  for (const entry of ordered) {
    const after = entry.after ?? {};
    const before = entry.before;
    const stockEntry = entry.action.startsWith("PHARMACY_PRODUCT_");
    for (const key of Object.keys(after)) {
      if (key === "code") continue; // the ICN never changes
      if (key === "name" && NAMING_ONLY.has(entry.action)) continue;
      if (key === "stockedAtClinic" && stocking) continue; // the title says it
      if (!before && isEmpty(after[key])) continue; // an addition lists what was filled in
      const label = (stockEntry ? STOCK_FIELDS[key] : undefined) ?? FIELDS[key] ?? spelledOut(key);
      if (labels.has(label)) continue;
      labels.add(label);
      if (key.endsWith("Id")) rows.push({ key, label, after: "Changed" });
      else if (before && key in before) rows.push({ key, label, before: show(key, before[key]), after: show(key, after[key]) });
      else rows.push({ key, label, after: show(key, after[key]) });
    }
  }
  rows.sort((a, b) => rank(a.key) - rank(b.key));
  const first = entries[0];
  return { id: first.id, title, at: first.at, byName: first.byName, clinic, rows };
}

// Tshwane's Change Log tab: who changed what on this product, newest first,
// from the audit trail. One save is one card: an edit lists the fields it
// changed, old and new; an addition lists what was filled in.
export function ChangeLog({ productId }: { productId: string }) {
  const changes = useQuery({
    queryKey: [...pharmacyKeys.catalogue.all, "changes", productId],
    queryFn: () => getProductChanges(productId),
    select: (data) => groupSaves(data).map(toSave),
  });

  if (changes.isError) return <ErrorState message={describeError(changes.error)} onRetry={() => void changes.refetch()} />;
  if (changes.isLoading) return <SkeletonRows rows={5} />;
  if (!changes.data?.length) return <EmptyState icon={History} title="No changes recorded yet" />;

  return (
    <ol className="space-y-3" aria-label="Change log">
      {changes.data.map((save) => (
        <li key={save.id} className="rounded-lg border border-border-subtle px-4 py-3">
          <div className="flex flex-wrap items-baseline justify-between gap-2">
            <span className="text-[14px] font-semibold text-text-primary">{save.title}</span>
            <span className="text-[12.5px] text-text-secondary">
              {formatDateTime(save.at)}
              {save.byName && ` · ${save.byName}`}
              {save.clinic && !save.title.endsWith(save.clinic) && ` · ${save.clinic}`}
            </span>
          </div>
          <SaveDetails rows={save.rows} />
        </li>
      ))}
    </ol>
  );
}

function SaveDetails({ rows }: { rows: Row[] }) {
  const [showAll, setShowAll] = useState(false);
  if (rows.length === 0) return null;
  const shown = showAll ? rows : rows.slice(0, SHOWN_AT_FIRST);
  return (
    <>
      <dl className="mt-2 grid grid-cols-1 gap-x-6 gap-y-1 text-[13px] sm:grid-cols-2">
        {shown.map((row) => (
          <div key={row.label} className="flex min-w-0 gap-2">
            <dt className="shrink-0 text-text-secondary">{row.label}</dt>
            <dd className="min-w-0 break-words text-text-primary">
              {row.before !== undefined ? (
                <>
                  <span className="text-text-secondary line-through">{row.before}</span> → {row.after}
                </>
              ) : (
                row.after
              )}
            </dd>
          </div>
        ))}
      </dl>
      {rows.length > SHOWN_AT_FIRST && (
        <button
          type="button"
          onClick={() => setShowAll((v) => !v)}
          className="mt-2 text-[13px] font-medium text-brand-700 hover:underline"
          aria-expanded={showAll}
        >
          {showAll ? "Show fewer" : `Show all ${rows.length} details`}
        </button>
      )}
    </>
  );
}
