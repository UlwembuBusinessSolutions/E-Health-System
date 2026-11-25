import { useEffect, useMemo, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import clsx from "clsx";
import { ChevronLeft, ChevronRight, ClipboardList, Download, ExternalLink, Loader2, Search, X } from "lucide-react";
import { defaultFacilityId, getFacilities } from "@/shared/api/facilities";
import { exportVisits, listVisits, type VisitListStatus } from "@/shared/api/visits";
import { ApiError } from "@/shared/api/client";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { useServiceStreams } from "@/shared/lib/useServiceStreams";
import { VISIT_STATUS_OPTIONS } from "@/shared/lib/visitOptions";

// Patient Registration -> Patients' Visits (Tshwane's visit list): every visit
// at a clinic between two dates, newest first, with where each one has got to
// (status) and who consulted. Filters live in the address, so a refresh or a
// shared link shows the same list.

const PAGE_SIZES = [10, 20, 50, 100];
const dateTime = new Intl.DateTimeFormat("en-ZA", { day: "2-digit", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" });
const dateOnly = new Intl.DateTimeFormat("en-ZA", { day: "2-digit", month: "short", year: "numeric" });
const timeOnly = new Intl.DateTimeFormat("en-ZA", { hour: "2-digit", minute: "2-digit" });

function isoDate(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}
function daysAgo(n: number): string {
  const d = new Date();
  d.setDate(d.getDate() - n);
  return isoDate(d);
}
function monthStart(): string {
  const d = new Date();
  return isoDate(new Date(d.getFullYear(), d.getMonth(), 1));
}

const QUICK_RANGES: Array<{ label: string; from: () => string; to: () => string }> = [
  { label: "Today", from: () => daysAgo(0), to: () => daysAgo(0) },
  { label: "Yesterday", from: () => daysAgo(1), to: () => daysAgo(1) },
  { label: "Last 7 days", from: () => daysAgo(6), to: () => daysAgo(0) },
  { label: "This month", from: monthStart, to: () => daysAgo(0) },
];

const TONE_CLASS: Record<string, string> = {
  neutral: "bg-surface-sunken text-text-secondary",
  info: "bg-brand-50 text-brand-700",
  progress: "bg-brand-500/15 text-brand-700",
  good: "bg-success-50 text-success-600",
  warn: "bg-warning-50 text-warning-600",
  bad: "bg-critical-50 text-critical-600",
};

function StatusBadge({ status }: { status: VisitListStatus }) {
  const option = VISIT_STATUS_OPTIONS.find((o) => o.value === status);
  return (
    <span className={clsx("inline-flex whitespace-nowrap rounded-full px-2.5 py-1 text-[11.5px] font-semibold", TONE_CLASS[option?.tone ?? "neutral"])}>
      {option?.label ?? status}
    </span>
  );
}

function useDebounced<T>(value: T, delay = 350): T {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const timer = window.setTimeout(() => setDebounced(value), delay);
    return () => window.clearTimeout(timer);
  }, [value, delay]);
  return debounced;
}

export function PatientsVisitsPage() {
  const [params, setParams] = useSearchParams();
  const facilitiesQuery = useQuery({ queryKey: ["facilities"], queryFn: getFacilities });
  const clinics = useMemo(
    () => (facilitiesQuery.data ?? []).filter((f) => f.type === "CLINIC" || f.type === "HOSPITAL"),
    [facilitiesQuery.data],
  );
  const streams = useServiceStreams();

  const facilityId = params.get("clinic") ?? defaultFacilityId(clinics) ?? "";
  const from = params.get("from") ?? daysAgo(0);
  const to = params.get("to") ?? daysAgo(0);
  const staffId = params.get("staff") ?? "";
  const status = (params.get("status") ?? "") as VisitListStatus | "";
  const page = Math.max(0, Number(params.get("page") ?? "0") || 0);
  const size = PAGE_SIZES.includes(Number(params.get("size"))) ? Number(params.get("size")) : 20;
  const [searchInput, setSearchInput] = useState(params.get("q") ?? "");
  const q = useDebounced(searchInput.trim());

  // Any filter change starts again from the first page.
  function update(changes: Record<string, string | null>, keepPage = false) {
    const next = new URLSearchParams(window.location.search);
    for (const [key, value] of Object.entries(changes)) {
      if (value) next.set(key, value);
      else next.delete(key);
    }
    if (!keepPage) next.delete("page");
    setParams(next, { replace: true });
  }
  useEffect(() => {
    if ((params.get("q") ?? "") !== q) update({ q: q || null });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [q]);

  const rangeError = from && to && to < from ? "The end date can't be before the start date." : null;
  const query = useQuery({
    queryKey: ["visits", "list", facilityId, from, to, q, staffId, status, page, size],
    queryFn: () => listVisits({ facilityId, from, to, q: q || undefined, staffId: staffId || undefined, status, page, size }),
    enabled: !!facilityId && !!from && !!to && !rangeError,
    placeholderData: keepPreviousData,
  });
  const data = query.data;
  const items = data?.items ?? [];
  const totalPages = data?.totalPages ?? 0;
  const firstRow = page * size + 1;

  // A page past the end (e.g. after narrowing the search) goes back to the last one.
  useEffect(() => {
    if (data && data.totalItems > 0 && items.length === 0 && page > 0) update({ page: String(Math.max(0, totalPages - 1)) }, true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [data]);

  // Every visit the filters match, as a CSV file.
  const [exporting, setExporting] = useState(false);
  const [exportError, setExportError] = useState<string | null>(null);
  async function exportCsv() {
    setExporting(true);
    setExportError(null);
    try {
      await exportVisits({ facilityId, from, to, q: q || undefined, staffId: staffId || undefined, status });
    } catch (error) {
      setExportError(error instanceof ApiError ? error.message : "The visits couldn't be exported. Try again.");
    } finally {
      setExporting(false);
    }
  }

  const activeRange = QUICK_RANGES.find((r) => r.from() === from && r.to() === to)?.label;
  const filtered = !!(q || staffId || status);

  return (
    <div className="mx-auto flex w-full max-w-7xl flex-col gap-5">
      <PageHeader
        title="Patients' visits"
        description="Every visit at the clinic between two dates, with where it has got to and who consulted."
      />

      <Card className="p-5">
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <Select
            label="Clinic"
            required
            options={clinics.map((c) => ({ value: c.id, label: c.name }))}
            value={facilityId}
            onChange={(e) => update({ clinic: e.target.value, staff: null })}
          />
          <Select
            label="Staff"
            placeholder="All staff"
            options={(data?.staff ?? []).map((s) => ({ value: s.id, label: s.name }))}
            value={staffId}
            onChange={(e) => update({ staff: e.target.value || null })}
            hint="Who consulted"
          />
          <DateField label="Start date" value={from} max={to || undefined} onChange={(value) => update({ from: value })} />
          <DateField label="End date" value={to} min={from || undefined} onChange={(value) => update({ to: value })} />
        </div>
        <div className="mt-4 flex flex-wrap items-end gap-3">
          <div className="min-w-[240px] flex-1">
            <label htmlFor="visit-search" className="mb-1.5 block text-[13px] font-medium text-text-primary">
              Search
            </label>
            <div className="relative">
              <Search className="pointer-events-none absolute inset-y-0 left-3 my-auto size-4 text-text-secondary" aria-hidden />
              <input
                id="visit-search"
                type="search"
                value={searchInput}
                onChange={(e) => setSearchInput(e.target.value)}
                placeholder="MPI number, visit number or name"
                className="h-11 w-full rounded-lg border border-border-strong bg-surface-raised pl-10 pr-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
              />
            </div>
          </div>
          <div className="w-full sm:w-56">
            <Select
              label="Status"
              placeholder="All statuses"
              options={VISIT_STATUS_OPTIONS.map((o) => ({ value: o.value, label: o.label }))}
              value={status}
              onChange={(e) => update({ status: e.target.value || null })}
            />
          </div>
          <div className="flex flex-wrap gap-1.5" role="group" aria-label="Quick date ranges">
            {QUICK_RANGES.map((r) => (
              <button
                key={r.label}
                type="button"
                aria-pressed={activeRange === r.label}
                onClick={() => update({ from: r.from(), to: r.to() })}
                className={clsx(
                  "h-11 rounded-lg border px-3 text-[13px] font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                  activeRange === r.label
                    ? "border-brand-500 bg-brand-500 text-white"
                    : "border-border-strong bg-surface-raised text-text-secondary hover:text-text-primary",
                )}
              >
                {r.label}
              </button>
            ))}
          </div>
        </div>
        {rangeError && (
          <p role="alert" className="mt-3 text-[13px] text-critical-600">
            {rangeError}
          </p>
        )}
      </Card>

      <Card className="overflow-hidden">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border-subtle px-5 py-3.5">
          <p className="flex items-center gap-2 text-[14px] text-text-primary" role="status">
            {query.isFetching && <Loader2 className="size-4 animate-spin text-text-secondary" aria-hidden />}
            {data ? (
              <>
                <span className="font-semibold">{data.totalItems}</span> visit{data.totalItems === 1 ? "" : "s"} at{" "}
                {data.facilityName}
                <span className="text-text-secondary">
                  {" "}
                  · {from === to ? dateOnly.format(new Date(`${from}T00:00:00`)) : `${dateOnly.format(new Date(`${from}T00:00:00`))} – ${dateOnly.format(new Date(`${to}T00:00:00`))}`}
                </span>
              </>
            ) : (
              "Loading visits…"
            )}
          </p>
          <div className="flex flex-wrap items-center gap-2">
            {filtered && (
              <Button
                variant="ghost"
                icon={<X className="size-4" aria-hidden />}
                onClick={() => {
                  setSearchInput("");
                  update({ q: null, staff: null, status: null });
                }}
              >
                Clear filters
              </Button>
            )}
            <Button
              variant="secondary"
              icon={<Download className="size-4" aria-hidden />}
              loading={exporting}
              disabled={!data || data.totalItems === 0}
              onClick={() => void exportCsv()}
              title="Every visit these filters match, not just this page"
            >
              Export CSV
            </Button>
          </div>
        </div>

        {exportError && (
          <p role="alert" className="border-b border-border-subtle bg-critical-50 px-5 py-2.5 text-[13px] text-critical-600">
            {exportError}
          </p>
        )}
        {query.isError ? (
          <div role="alert" className="space-y-3 p-6">
            <p className="text-[14px] text-text-primary">
              {query.error instanceof ApiError ? query.error.message : "The visits couldn't be loaded."}
            </p>
            <Button variant="secondary" onClick={() => void query.refetch()}>
              Retry
            </Button>
          </div>
        ) : data && items.length === 0 ? (
          <div className="px-6 py-12 text-center">
            <ClipboardList className="mx-auto mb-3 size-8 text-text-secondary" aria-hidden />
            <p className="font-medium text-text-primary">{filtered ? "No visits match" : "No visits in these dates"}</p>
            <p className="mt-1 text-[13px] text-text-secondary">
              {filtered ? "Try another search, staff member or status." : "Choose other dates or another clinic."}
            </p>
          </div>
        ) : (
          <>
            {/* Wide screens: the register as a table. */}
            <div className="hidden overflow-x-auto lg:block">
              <table className="w-full text-left text-[13px]">
                <thead className="bg-surface-sunken/60 text-[11.5px] uppercase tracking-wide text-text-secondary">
                  <tr>
                    {["Sr No", "Clinic", "MPI No.", "Visit No.", "Visit date", "First name", "Last name", "Status", "Consultation date", "Consultation by", "Action"].map((h) => (
                      <th key={h} scope="col" className="whitespace-nowrap px-3 py-3 font-semibold">
                        {h}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody className="divide-y divide-border-subtle">
                  {items.map((v, i) => (
                    <tr key={v.visitId} className="align-top hover:bg-surface-sunken/40">
                      <td className="py-3 pl-4 pr-2 text-text-secondary">{firstRow + i}</td>
                      <td className="px-3 py-3 text-text-primary">{data?.facilityName}</td>
                      <td className="whitespace-nowrap px-3 py-3 font-mono text-[13px] text-text-primary">{v.mpiNumber}</td>
                      <td className="whitespace-nowrap px-3 py-3">
                        <span className="block font-mono text-[13px] font-semibold text-text-primary">{v.visitNumber}</span>
                        <span className="block text-[12px] text-text-secondary" title={streams.label(v.serviceStream)}>
                          {v.tokenCode ? `Ticket ${v.tokenCode}` : streams.label(v.serviceStream)}
                        </span>
                      </td>
                      <td className="whitespace-nowrap px-3 py-3 text-text-primary">
                        <span className="block">{dateOnly.format(new Date(v.visitDateTime))}</span>
                        <span className="block text-[12px] text-text-secondary">{timeOnly.format(new Date(v.visitDateTime))}</span>
                      </td>
                      <td className="px-3 py-3 text-text-primary">{v.firstName}</td>
                      <td className="px-3 py-3 text-text-primary">{v.lastName}</td>
                      <td className="px-3 py-3">
                        <StatusBadge status={v.status} />
                      </td>
                      <td className="whitespace-nowrap px-3 py-3 text-text-primary">
                        {v.consultationDate ? (
                          <>
                            <span className="block">{dateOnly.format(new Date(v.consultationDate))}</span>
                            <span className="block text-[12px] text-text-secondary">{timeOnly.format(new Date(v.consultationDate))}</span>
                          </>
                        ) : (
                          <span className="text-text-secondary">—</span>
                        )}
                      </td>
                      <td className="px-3 py-3 text-text-primary">{v.consultationBy ?? <span className="text-text-secondary">—</span>}</td>
                      <td className="px-3 py-3">
                        <Link
                          to={`/app/patients/${v.patientId}?tab=visits`}
                          className="inline-flex items-center gap-1 whitespace-nowrap rounded-lg border border-border-strong px-2.5 py-1.5 text-[12.5px] font-medium text-text-primary hover:bg-surface-sunken"
                          aria-label={`Open ${v.firstName} ${v.lastName}'s visits`}
                        >
                          Open
                        </Link>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {/* Narrow screens: one card per visit. */}
            <ul className="divide-y divide-border-subtle lg:hidden">
              {items.map((v, i) => (
                <li key={v.visitId} className="p-4">
                  <div className="flex items-start justify-between gap-3">
                    <div className="min-w-0">
                      <p className="text-[12px] text-text-secondary">#{firstRow + i}</p>
                      <p className="font-semibold text-text-primary">
                        {v.firstName} {v.lastName}
                      </p>
                      <p className="font-mono text-[12.5px] text-text-secondary">
                        {v.mpiNumber} · {v.visitNumber}
                      </p>
                    </div>
                    <StatusBadge status={v.status} />
                  </div>
                  <p className="mt-2 text-[12.5px] text-text-secondary">
                    {dateTime.format(new Date(v.visitDateTime))}
                    {v.tokenCode ? ` · ${v.tokenCode}` : ""} · {streams.label(v.serviceStream)}
                  </p>
                  {v.consultationBy && (
                    <p className="mt-1 text-[12.5px] text-text-secondary">
                      Consulted by {v.consultationBy}
                      {v.consultationDate ? ` · ${dateTime.format(new Date(v.consultationDate))}` : ""}
                    </p>
                  )}
                  <Link to={`/app/patients/${v.patientId}?tab=visits`} className="mt-2 inline-flex items-center gap-1 text-[13px] font-medium text-brand-600">
                    Open <ExternalLink className="size-3.5" aria-hidden />
                  </Link>
                </li>
              ))}
            </ul>
          </>
        )}

        {data && data.totalItems > 0 && (
          <nav aria-label="Pages" className="flex flex-wrap items-center justify-between gap-3 border-t border-border-subtle px-5 py-3">
            <div className="flex items-center gap-2 text-[13px] text-text-secondary">
              Showing {firstRow}–{firstRow + items.length - 1} of {data.totalItems}
              <label className="ml-3 flex items-center gap-1.5">
                Rows
                <select
                  value={size}
                  onChange={(e) => update({ size: e.target.value })}
                  className="h-9 rounded-lg border border-border-strong bg-surface-raised px-2 text-[13px] text-text-primary"
                >
                  {PAGE_SIZES.map((n) => (
                    <option key={n} value={n}>
                      {n}
                    </option>
                  ))}
                </select>
              </label>
            </div>
            <div className="flex items-center gap-1.5">
              <Button
                variant="secondary"
                icon={<ChevronLeft className="size-4" aria-hidden />}
                disabled={page === 0}
                onClick={() => update({ page: String(page - 1) }, true)}
              >
                Previous
              </Button>
              <span className="px-2 text-[13px] text-text-secondary">
                Page {page + 1} of {Math.max(totalPages, 1)}
              </span>
              <Button
                variant="secondary"
                disabled={page + 1 >= totalPages}
                onClick={() => update({ page: String(page + 1) }, true)}
              >
                Next <ChevronRight className="ml-1 size-4" aria-hidden />
              </Button>
            </div>
          </nav>
        )}
      </Card>
    </div>
  );
}

function DateField({
  label,
  value,
  min,
  max,
  onChange,
}: {
  label: string;
  value: string;
  min?: string;
  max?: string;
  onChange: (value: string) => void;
}) {
  const id = `visits-${label.toLowerCase().replace(/\s+/g, "-")}`;
  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block text-[13px] font-medium text-text-primary">
        {label} <span className="text-danger-500">*</span>
      </label>
      <input
        id={id}
        type="date"
        required
        value={value}
        min={min}
        max={max}
        onChange={(e) => e.target.value && onChange(e.target.value)}
        className="h-11 w-full rounded-lg border border-border-strong bg-surface-raised px-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
      />
    </div>
  );
}
