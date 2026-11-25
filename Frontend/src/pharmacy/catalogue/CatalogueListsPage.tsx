import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { ArrowLeft, ChevronRight } from "lucide-react";
import { PageHeader } from "@/shared/components/PageHeader";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { describeError } from "@/pharmacy/lib/problem";
import type { CatalogueListCode } from "@/shared/api/pharmacyCatalogue";
import { LookupManagerDialog } from "./LookupManagerDialog";
import { useCatalogueLookups } from "./useCatalogueLookups";

// Which part of the editor each list feeds, so a manager knows what a change touches.
const USED_ON: Record<CatalogueListCode, string> = {
  GENERIC_NAME: "Code & Description",
  STRENGTH: "Code & Description",
  TRADE_NAME: "Code & Description",
  DOSAGE_FORM: "Code & Description",
  EXTENDED_PROPERTY: "Code & Description",
  PACK_TYPE: "Pack & Pricing",
  CONTRACT: "Pack & Pricing, list filter",
  ROUTE: "Dispensing",
  DIRECTION: "Dispensing",
  ADMINISTRATION_UNIT: "Dispensing",
  STORAGE_TEMPERATURE: "Dispensing",
  GROUP_1: "Classification, list filter",
  GROUP_2: "Classification, list filter",
  CATEGORY: "Classification, list filter",
  RESTRICTION: "Classification",
  FORMULARY_LEVEL: "Classification",
  EML_STATUS: "Classification",
  BIN_LOCATION: "Status & Stock, list filter",
  BIN_CATEGORY: "Bin locations (their category)",
};

// Product Catalogue -> Sub-lists: every dropdown of the catalogue in one
// place. A change here shows at once in every select that uses the list.
export function CatalogueListsPage() {
  const [searchParams] = useSearchParams();
  const lookups = useCatalogueLookups();
  const [open, setOpen] = useState<CatalogueListCode | null>(null);
  const facilityQuery = searchParams.get("facilityId") ? `?facilityId=${searchParams.get("facilityId")}` : "";

  return (
    <div>
      <Link to={`/app/pharmacy/catalogue${facilityQuery}`} className="mb-3 inline-flex items-center gap-1.5 text-[13.5px] font-medium text-text-secondary hover:text-brand-700">
        <ArrowLeft className="size-4" aria-hidden />
        Product Catalogue
      </Link>
      <PageHeader title="Catalogue sub-lists" description="The choices behind every dropdown on a product: add new ones, rename them or switch them off." />

      {lookups.query.isError ? (
        <ErrorState message={describeError(lookups.query.error)} onRetry={() => void lookups.query.refetch()} />
      ) : lookups.query.isLoading ? (
        <SkeletonRows rows={6} />
      ) : (
        <ul className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-3">
          {lookups.lists.map((list) => {
            const active = list.items.filter((i) => i.active).length;
            const off = list.items.length - active;
            return (
              <li key={list.code}>
                <button
                  type="button"
                  onClick={() => setOpen(list.code)}
                  className="flex w-full items-center gap-3 rounded-xl border border-border-subtle bg-surface-raised p-4 text-left shadow-card transition-colors hover:border-brand-300 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
                >
                  <span className="min-w-0 flex-1">
                    <span className="block text-[14.5px] font-semibold text-text-primary">{list.title}</span>
                    <span className="mt-0.5 block text-[12.5px] text-text-secondary">Used on {USED_ON[list.code]}</span>
                    <span className="mt-2 block truncate text-[13px] text-text-secondary">
                      {list.items.length === 0 ? "No choices yet" : list.items.filter((i) => i.active).slice(0, 5).map((i) => i.label).join(", ") + (active > 5 ? "…" : "")}
                    </span>
                  </span>
                  <span className="shrink-0 text-right">
                    <span className="block font-mono text-[20px] tabular-nums text-text-primary">{active}</span>
                    {off > 0 && <span className="block text-[11.5px] text-text-secondary">{off} off</span>}
                  </span>
                  <ChevronRight className="size-4 shrink-0 text-text-secondary" aria-hidden />
                </button>
              </li>
            );
          })}
        </ul>
      )}

      <LookupManagerDialog list={open} lookups={lookups} onClose={() => setOpen(null)} />
    </div>
  );
}
