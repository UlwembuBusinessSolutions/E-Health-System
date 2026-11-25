import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import clsx from "clsx";
import { Building2, Eye, Landmark, Pencil, Plus } from "lucide-react";
import { getFacilities } from "@/shared/api/facilities";
import { listDemanders, type UnitType } from "@/shared/api/pharmacyDemanders";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { FilterChips } from "@/pharmacy/components/FilterChips";
import { SearchInput } from "@/pharmacy/components/SearchInput";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { unitTypeLabel } from "./demanderForm";

type StatusFilter = "active" | "inactive" | "all";

export function UnitTypeBadge({ type }: { type: UnitType }) {
  return <span className="whitespace-nowrap rounded-full bg-surface-sunken px-2 py-0.5 text-[12px] font-medium text-text-accent">{unitTypeLabel(type)}</span>;
}

/** Tshwane's Demander List (Pharmacy > Distributors > Demanders). */
export function DemandersPage() {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const clinicId = params.get("clinicId") ?? "";
  const status = (params.get("status") as StatusFilter | null) ?? "active";
  const [query, setQuery] = useState("");
  const facilities = useQuery({ queryKey: ["facilities"], queryFn: getFacilities, staleTime: 5 * 60_000 });
  const filters = { clinicId: clinicId || undefined, status, q: query || undefined };
  const demanders = useQuery({ queryKey: pharmacyKeys.demanders.list(filters), queryFn: () => listDemanders(filters), placeholderData: keepPreviousData });

  function setParam(key: string, value: string | null) {
    setParams((current) => {
      const next = new URLSearchParams(current);
      if (value) next.set(key, value);
      else next.delete(key);
      return next;
    }, { replace: true });
  }

  const rows = demanders.data ?? [];
  return (
    <div>
      <PageHeader
        title="Demanders"
        description="The wards, outpatient clinics, consultation rooms and sub-pharmacies that requisition stock from a clinic's store."
        action={
          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" icon={<Landmark className="size-4" aria-hidden />} onClick={() => navigate("/app/pharmacy/cost-centres")}>
              Accounts & cost centres
            </Button>
            <Button icon={<Plus className="size-4" aria-hidden />} onClick={() => navigate(`/app/pharmacy/demanders/new${clinicId ? `?facilityId=${clinicId}` : ""}`)}>
              Add demander
            </Button>
          </div>
        }
      />
      <Card className="p-0">
        <div className="flex flex-col gap-3 border-b border-border-subtle p-4 lg:flex-row lg:items-end">
          <div className="w-full lg:w-64">
            <Select
              label="Filter by clinic"
              value={clinicId}
              onChange={(e) => setParam("clinicId", e.target.value || null)}
              options={[{ value: "", label: "All clinics" }, ...(facilities.data ?? []).map((f) => ({ value: f.id, label: f.name }))]}
            />
          </div>
          <div className="flex-1">
            <SearchInput label="Search demanders" placeholder="Search by code, name, description or contact" onSearch={setQuery} />
          </div>
          <FilterChips<StatusFilter>
            label="Status"
            value={status}
            onChange={(v) => setParam("status", v && v !== "active" ? v : null)}
            options={[{ value: "active", label: "Active" }, { value: "inactive", label: "Inactive" }, { value: "all", label: "All" }]}
          />
        </div>
        {demanders.isError ? (
          <ErrorState message={describeError(demanders.error)} onRetry={() => void demanders.refetch()} />
        ) : demanders.isLoading ? (
          <SkeletonRows rows={6} />
        ) : rows.length === 0 ? (
          <EmptyState
            icon={Building2}
            title={query ? "No demanders match your search" : "No demanders here yet"}
            description={query ? "Try another code or name." : "Add the wards, clinics and rooms that requisition stock."}
            action={!query && <Button icon={<Plus className="size-4" aria-hidden />} onClick={() => navigate("/app/pharmacy/demanders/new")}>Add demander</Button>}
          />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[60rem] text-[13.5px]" aria-label="Demanders">
              <thead>
                <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                  <th scope="col" className="px-4 py-3">#</th>
                  <th scope="col" className="px-3 py-3">Clinic</th>
                  <th scope="col" className="px-3 py-3">Code</th>
                  <th scope="col" className="px-3 py-3">Demander name</th>
                  <th scope="col" className="px-3 py-3">Type</th>
                  <th scope="col" className="px-3 py-3">Contact person</th>
                  <th scope="col" className="px-3 py-3">Phone</th>
                  <th scope="col" className="px-3 py-3">Store</th>
                  <th scope="col" className="px-3 py-3 text-right">Items</th>
                  <th scope="col" className="px-3 py-3">Status</th>
                  <th scope="col" className="px-4 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border-subtle">
                {rows.map((d, i) => (
                  <tr key={d.id} className="hover:bg-surface-sunken">
                    <td className="px-4 py-2.5 tabular-nums text-text-secondary">{i + 1}</td>
                    <td className="px-3 py-2.5">{d.clinicName}</td>
                    <td className="px-3 py-2.5 font-mono text-[12.5px]">{d.code}</td>
                    <td className="px-3 py-2.5">
                      <Link to={`/app/pharmacy/demanders/${d.id}`} className="font-medium text-text-primary hover:text-text-accent hover:underline">{d.name}</Link>
                      {(d.description || d.dispensing) && (
                        <span className="block text-[12.5px] text-text-secondary">{[d.description, d.dispensing ? "Dispensing" : null].filter(Boolean).join(" · ")}</span>
                      )}
                    </td>
                    <td className="px-3 py-2.5"><UnitTypeBadge type={d.unitType} /></td>
                    <td className="px-3 py-2.5">{d.contactName ?? "—"}</td>
                    <td className="px-3 py-2.5 tabular-nums">{d.phone ?? "—"}</td>
                    <td className="px-3 py-2.5">{d.storeName}</td>
                    <td className="px-3 py-2.5 text-right tabular-nums">{d.authorisedItems}</td>
                    <td className="px-3 py-2.5">
                      <span className={clsx("rounded-full px-2 py-0.5 text-[12px] font-semibold", d.active ? "bg-success-50 text-success-600" : "bg-ink-100 text-ink-600")}>
                        {d.active ? "Active" : "Inactive"}
                      </span>
                    </td>
                    <td className="px-4 py-2.5">
                      <div className="flex justify-end gap-1">
                        <Link to={`/app/pharmacy/demanders/${d.id}`} className="grid size-9 place-items-center rounded-lg text-text-secondary hover:bg-surface-raised hover:text-text-accent" aria-label={`View ${d.name}`} title="View">
                          <Eye className="size-4" aria-hidden />
                        </Link>
                        <Link to={`/app/pharmacy/demanders/${d.id}/edit`} className="grid size-9 place-items-center rounded-lg text-text-secondary hover:bg-surface-raised hover:text-text-accent" aria-label={`Edit ${d.name}`} title="Edit">
                          <Pencil className="size-4" aria-hidden />
                        </Link>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
    </div>
  );
}
