import { useMemo, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { Eye, GitMerge, Pencil, Plus, Star, Truck } from "lucide-react";
import { getFacilities } from "@/shared/api/facilities";
import { ApiError } from "@/shared/api/client";
import { listSuppliers, makeDefaultSupplier, supplierTypeLabel, type Supplier, type SupplierStatus } from "@/shared/api/pharmacySuppliers";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ConfirmDialog } from "@/pharmacy/components/ConfirmDialog";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { FilterChips } from "@/pharmacy/components/FilterChips";
import { SearchInput } from "@/pharmacy/components/SearchInput";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { MergeSuppliersDialog } from "./MergeSuppliersDialog";

type StatusFilter = "active" | "inactive" | "all";
const STATUS_OF: Record<StatusFilter, SupplierStatus | undefined> = { active: "ACTIVE", inactive: "ARCHIVED", all: undefined };

const matches = (s: Supplier, needle: string) =>
  !needle || [s.name, s.code, s.shortName, s.contactName, s.phone, s.email].some((v) => v?.toLowerCase().includes(needle));

/** Tshwane's Supplier List (Pharmacy > Distributors > Suppliers). */
export function SuppliersPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const [params, setParams] = useSearchParams();
  const clinicId = params.get("clinicId") ?? "";
  const statusFilter = (params.get("status") as StatusFilter | null) ?? "active";
  const [query, setQuery] = useState("");
  const [override, setOverride] = useState<{ supplier: Supplier; facilityId: string | null; message: string } | null>(null);
  const [merging, setMerging] = useState(false);

  const facilities = useQuery({ queryKey: ["facilities"], queryFn: getFacilities, staleTime: 5 * 60_000 });
  const filters = { clinicId: clinicId || undefined, status: STATUS_OF[statusFilter] };
  const suppliers = useQuery({
    queryKey: pharmacyKeys.suppliers.filtered(filters),
    queryFn: () => listSuppliers(filters),
    placeholderData: keepPreviousData,
  });
  const active = useQuery({ queryKey: pharmacyKeys.suppliers.list("ACTIVE"), queryFn: () => listSuppliers({ status: "ACTIVE" }) });
  const rows = useMemo(() => (suppliers.data ?? []).filter((s) => matches(s, query.trim().toLowerCase())), [suppliers.data, query]);
  const clinicName = facilities.data?.find((f) => f.id === clinicId)?.name ?? null;

  function setParam(key: string, value: string | null) {
    setParams((current) => {
      const next = new URLSearchParams(current);
      if (value) next.set(key, value);
      else next.delete(key);
      return next;
    }, { replace: true });
  }

  const makeDefault = useMutation({
    mutationFn: ({ supplier, facilityId, force }: { supplier: Supplier; facilityId: string | null; force: boolean }) =>
      makeDefaultSupplier(supplier.id, facilityId, force),
    onSuccess: (view) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.suppliers.all });
      setOverride(null);
      showToast(`${view.details.name} is now the default supplier for ${view.defaultFor.at(-1) ?? "the clinic"}.`, "success");
    },
    onError: (error, { supplier, facilityId }) => {
      if (error instanceof ApiError && error.status === 409 && error.fieldErrors?.confirm === "replaceDefault") {
        setOverride({ supplier, facilityId, message: error.message });
        return;
      }
      setOverride(null);
      showToast(describeError(error, "The default supplier couldn't be set."), "error");
    },
  });

  // A supplier is made default for its own clinic; one without a clinic
  // for the clinic chosen in the filter.
  function defaultCell(s: Supplier) {
    const forClinic = s.clinicName ?? clinicName;
    if (forClinic && s.defaultFor.includes(forClinic)) {
      return <span className="inline-flex items-center gap-1 rounded-full bg-warning-50 px-2 py-0.5 text-[12px] font-semibold text-warning-600"><Star className="size-3" aria-hidden />Default</span>;
    }
    if (s.status !== "ACTIVE" || !forClinic) return <span className="text-text-tertiary">—</span>;
    return (
      <button
        type="button"
        onClick={() => makeDefault.mutate({ supplier: s, facilityId: s.facilityId ? null : clinicId, force: false })}
        disabled={makeDefault.isPending}
        className="rounded-full border border-warning-500/50 bg-warning-50 px-2.5 py-0.5 text-[12px] font-medium text-warning-600 hover:brightness-95 disabled:opacity-60"
        aria-label={`Make ${s.name} the default supplier for ${forClinic}`}
      >
        Set default
      </button>
    );
  }

  return (
    <div>
      <PageHeader
        title="Suppliers"
        description="The companies the clinics order and receive stock from. Each supplier belongs to a clinic; a clinic can have one default supplier."
        action={
          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" icon={<GitMerge className="size-4" aria-hidden />} disabled={(active.data?.length ?? 0) < 2} onClick={() => setMerging(true)}>
              Merge suppliers
            </Button>
            <Button icon={<Plus className="size-4" aria-hidden />} onClick={() => navigate(`/app/pharmacy/suppliers/new${clinicId ? `?facilityId=${clinicId}` : ""}`)}>
              Add supplier
            </Button>
          </div>
        }
      />

      <Card className="p-0">
        <div className="flex flex-col gap-3 border-b border-border-subtle p-4 lg:flex-row lg:items-end">
          <div className="w-full lg:w-64">
            <Select
              label="Clinic"
              value={clinicId}
              onChange={(e) => setParam("clinicId", e.target.value || null)}
              options={[{ value: "", label: "All clinics" }, ...(facilities.data ?? []).map((f) => ({ value: f.id, label: f.name }))]}
            />
          </div>
          <div className="flex-1">
            <SearchInput label="Search suppliers" placeholder="Search by name, code, contact, phone or email" onSearch={setQuery} />
          </div>
          <FilterChips<StatusFilter>
            label="Status"
            value={statusFilter}
            onChange={(v) => setParam("status", v && v !== "active" ? v : null)}
            options={[{ value: "active", label: "Active" }, { value: "inactive", label: "Inactive" }, { value: "all", label: "All" }]}
          />
        </div>

        {suppliers.isError ? (
          <ErrorState message={describeError(suppliers.error)} onRetry={() => void suppliers.refetch()} />
        ) : suppliers.isLoading ? (
          <SkeletonRows rows={6} />
        ) : rows.length === 0 ? (
          <EmptyState
            icon={Truck}
            title={query ? "No suppliers match your search" : "No suppliers here yet"}
            description={query ? "Try another name or code." : "Add the companies this clinic orders from."}
            action={!query && <Button icon={<Plus className="size-4" aria-hidden />} onClick={() => navigate("/app/pharmacy/suppliers/new")}>Add supplier</Button>}
          />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[64rem] text-[13.5px]" aria-label="Suppliers">
              <thead>
                <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                  <th scope="col" className="px-4 py-3">#</th>
                  <th scope="col" className="px-3 py-3">Clinic</th>
                  <th scope="col" className="px-3 py-3">Code</th>
                  <th scope="col" className="px-3 py-3">Supplier name</th>
                  <th scope="col" className="px-3 py-3">Type</th>
                  <th scope="col" className="px-3 py-3">Contact person</th>
                  <th scope="col" className="px-3 py-3">Phone</th>
                  <th scope="col" className="px-3 py-3 text-right">Orders</th>
                  <th scope="col" className="px-3 py-3">Default</th>
                  <th scope="col" className="px-3 py-3">Status</th>
                  <th scope="col" className="px-4 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border-subtle">
                {rows.map((s, i) => (
                  <tr key={s.id} className="hover:bg-surface-sunken">
                    <td className="px-4 py-2.5 tabular-nums text-text-secondary">{i + 1}</td>
                    <td className="px-3 py-2.5">{s.clinicName ?? <span className="text-text-tertiary">No clinic</span>}</td>
                    <td className="px-3 py-2.5 font-mono text-[12.5px]">{s.code ?? "—"}</td>
                    <td className="px-3 py-2.5">
                      <Link to={`/app/pharmacy/suppliers/${s.id}`} className="font-medium text-text-primary hover:text-text-accent hover:underline">{s.name}</Link>
                      {s.shortName && <span className="ml-1.5 text-[12.5px] text-text-secondary">{s.shortName}</span>}
                    </td>
                    <td className="px-3 py-2.5">{s.type ? <span className="rounded-full bg-surface-sunken px-2 py-0.5 text-[12px] font-medium text-text-accent">{supplierTypeLabel(s.type)}</span> : "—"}</td>
                    <td className="px-3 py-2.5">{s.contactName ?? "—"}</td>
                    <td className="px-3 py-2.5 tabular-nums">{s.phone ?? "—"}</td>
                    <td className="px-3 py-2.5 text-right tabular-nums">{s.purchaseOrders}</td>
                    <td className="px-3 py-2.5">{defaultCell(s)}</td>
                    <td className="px-3 py-2.5">
                      <span className={clsx("rounded-full px-2 py-0.5 text-[12px] font-semibold", s.status === "ACTIVE" ? "bg-success-50 text-success-600" : "bg-ink-100 text-ink-600")}>
                        {s.status === "ACTIVE" ? "Active" : s.mergedIntoId ? "Merged" : "Inactive"}
                      </span>
                    </td>
                    <td className="px-4 py-2.5">
                      <div className="flex justify-end gap-1">
                        <Link to={`/app/pharmacy/suppliers/${s.id}`} className="grid size-9 place-items-center rounded-lg text-text-secondary hover:bg-surface-raised hover:text-text-accent" aria-label={`View ${s.name}`} title="View">
                          <Eye className="size-4" aria-hidden />
                        </Link>
                        {!s.mergedIntoId && (
                          <Link to={`/app/pharmacy/suppliers/${s.id}/edit`} className="grid size-9 place-items-center rounded-lg text-text-secondary hover:bg-surface-raised hover:text-text-accent" aria-label={`Edit ${s.name}`} title="Edit">
                            <Pencil className="size-4" aria-hidden />
                          </Link>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>

      <ConfirmDialog
        open={override !== null}
        title="Override default supplier?"
        body={override?.message ?? ""}
        confirmLabel="Yes, override"
        loading={makeDefault.isPending}
        onConfirm={() => override && makeDefault.mutate({ supplier: override.supplier, facilityId: override.facilityId, force: true })}
        onCancel={() => setOverride(null)}
      />
      {merging && (
        <MergeSuppliersDialog
          suppliers={active.data ?? []}
          onClose={() => setMerging(false)}
          onMerged={(kept, mergedAway) => {
            setMerging(false);
            showToast(`${mergedAway.name} merged into ${kept.name}.`, "success");
          }}
        />
      )}
    </div>
  );
}
