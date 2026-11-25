import { useState, type KeyboardEvent, type ReactNode } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { ArrowLeft, GitMerge, Mail, MapPin, Pencil, Phone, Power, Star } from "lucide-react";
import { ApiError } from "@/shared/api/client";
import {
  archiveSupplier,
  getSupplier,
  listSupplierPurchaseOrders,
  makeDefaultSupplier,
  reactivateSupplier,
  supplierTypeLabel,
  type Address,
  type SupplierView,
} from "@/shared/api/pharmacySuppliers";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ConfirmDialog } from "@/pharmacy/components/ConfirmDialog";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { formatDate, formatDateTime } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { formatRand } from "@/pharmacy/catalogue/catalogueRules";
import { ContactPersons } from "./ContactPersons";
import { LinkedProducts } from "./LinkedProducts";
import { MergeSuppliersDialog } from "./MergeSuppliersDialog";
import { SupplierReceiptsList } from "./SupplierReceiptsList";
import { initials } from "./supplierForm";
import { useSuppliers } from "./useSuppliers";

type Tab = "details" | "contacts" | "banking" | "transactions" | "notes" | "products";
const TABS: Array<{ id: Tab; label: string }> = [
  { id: "details", label: "Details" },
  { id: "contacts", label: "Contacts" },
  { id: "banking", label: "Banking" },
  { id: "transactions", label: "Transactions" },
  { id: "notes", label: "Notes" },
  { id: "products", label: "Linked products" },
];

/** Tshwane's Supplier View: one supplier with its details, contacts, banking, orders, notes and products. */
export function SupplierViewPage() {
  const { supplierId = "" } = useParams();
  const supplier = useQuery({ queryKey: pharmacyKeys.suppliers.detail(supplierId), queryFn: () => getSupplier(supplierId) });
  if (supplier.isError) return <ErrorState message={describeError(supplier.error)} onRetry={() => void supplier.refetch()} />;
  if (!supplier.data) return <SkeletonRows rows={8} />;
  return <SupplierViewBody supplier={supplier.data} />;
}

function SupplierViewBody({ supplier }: { supplier: SupplierView }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const [tab, setTab] = useState<Tab>("details");
  const [confirm, setConfirm] = useState<{ kind: "default" | "status"; message: string } | null>(null);
  const [merging, setMerging] = useState(false);
  const activeSuppliers = useSuppliers("ACTIVE");
  const d = supplier.details;
  const active = supplier.status === "ACTIVE";
  const refresh = () => void queryClient.invalidateQueries({ queryKey: pharmacyKeys.suppliers.all });

  const makeDefault = useMutation({
    mutationFn: (force: boolean) => makeDefaultSupplier(supplier.id, null, force),
    onSuccess: () => {
      refresh();
      setConfirm(null);
      showToast(`${d.name} is now the default supplier for ${supplier.clinicName}.`, "success");
    },
    onError: (error) => {
      if (error instanceof ApiError && error.status === 409 && error.fieldErrors?.confirm === "replaceDefault") {
        setConfirm({ kind: "default", message: error.message });
        return;
      }
      setConfirm(null);
      showToast(describeError(error, "The default supplier couldn't be set."), "error");
    },
  });
  const status = useMutation({
    mutationFn: () => (active ? archiveSupplier(supplier.id) : reactivateSupplier(supplier.id)),
    onSuccess: () => {
      refresh();
      setConfirm(null);
      showToast(active ? `${d.name} is now inactive.` : `${d.name} is active again.`, "success");
    },
    onError: (error) => {
      setConfirm(null);
      showToast(describeError(error, "The status couldn't be changed."), "error");
    },
  });

  function onTabKey(event: KeyboardEvent<HTMLButtonElement>) {
    if (event.key !== "ArrowRight" && event.key !== "ArrowLeft") return;
    const i = TABS.findIndex((t) => t.id === tab);
    const next = TABS[(i + (event.key === "ArrowRight" ? 1 : TABS.length - 1)) % TABS.length];
    setTab(next.id);
    document.getElementById(`supplier-view-tab-${next.id}`)?.focus();
  }

  const asListed = activeSuppliers.data?.find((s) => s.id === supplier.id);
  return (
    <div>
      <Link to="/app/pharmacy/suppliers" className="mb-3 inline-flex items-center gap-1.5 text-[13.5px] font-medium text-text-secondary hover:text-text-accent">
        <ArrowLeft className="size-4" aria-hidden />
        Suppliers
      </Link>

      <Card className="mb-4 p-5">
        <div className="flex flex-col gap-4 lg:flex-row lg:items-start">
          <span className="grid size-14 shrink-0 place-items-center rounded-2xl bg-surface-sunken text-[18px] font-semibold text-text-accent" aria-hidden>
            {initials(d.name) || "?"}
          </span>
          <div className="min-w-0 flex-1">
            <h1 className="text-[22px] font-semibold tracking-tight text-text-primary">
              {d.name}
              <span className="ml-2 text-[15px] font-normal text-text-secondary">– {supplier.clinicName ?? "No clinic"}</span>
            </h1>
            <div className="mt-1.5 flex flex-wrap items-center gap-x-4 gap-y-1.5 text-[13px] text-text-secondary">
              {d.code && <span>Code <span className="font-mono text-text-primary">{d.code}</span></span>}
              {d.type && <span className="rounded-full bg-surface-sunken px-2 py-0.5 text-[12px] font-medium text-text-accent">{supplierTypeLabel(d.type)}</span>}
              {d.generalAddress.city && <span className="inline-flex items-center gap-1"><MapPin className="size-3.5" aria-hidden />{d.generalAddress.city}</span>}
              {d.phone && <span className="inline-flex items-center gap-1"><Phone className="size-3.5" aria-hidden />{d.phone}</span>}
              {d.email && <a href={`mailto:${d.email}`} className="inline-flex items-center gap-1 hover:text-text-accent"><Mail className="size-3.5" aria-hidden />{d.email}</a>}
              <span className={clsx("rounded-full px-2 py-0.5 text-[12px] font-semibold", active ? "bg-success-50 text-success-600" : "bg-ink-100 text-ink-600")}>
                {active ? "Active" : "Inactive"}
              </span>
              {supplier.defaultFor.map((clinic) => (
                <span key={clinic} className="inline-flex items-center gap-1 rounded-full bg-warning-50 px-2 py-0.5 text-[12px] font-semibold text-warning-600">
                  <Star className="size-3" aria-hidden /> Default for {clinic}
                </span>
              ))}
            </div>
            {supplier.mergedIntoName && <p className="mt-1.5 text-[13px] text-text-secondary">Merged into {supplier.mergedIntoName}.</p>}
          </div>
          <div className="flex flex-wrap gap-2">
            {!supplier.mergedIntoId && (
              <Button variant="secondary" icon={<Power className="size-4" aria-hidden />} onClick={() => setConfirm({ kind: "status", message: "" })}>
                {active ? "Make inactive" : "Make active"}
              </Button>
            )}
            {active && supplier.clinicName && !supplier.defaultFor.includes(supplier.clinicName) && (
              <Button variant="secondary" icon={<Star className="size-4" aria-hidden />} loading={makeDefault.isPending && !confirm} onClick={() => makeDefault.mutate(false)}>
                Set default
              </Button>
            )}
            {active && asListed && (
              <Button variant="secondary" icon={<GitMerge className="size-4" aria-hidden />} onClick={() => setMerging(true)}>Merge</Button>
            )}
            <Button icon={<Pencil className="size-4" aria-hidden />} onClick={() => navigate(`/app/pharmacy/suppliers/${supplier.id}/edit`)}>Edit supplier</Button>
          </div>
        </div>
        <dl className="mt-5 grid grid-cols-2 gap-3 sm:grid-cols-4">
          <Stat label="Linked products" value={supplier.stats.linkedProducts.toLocaleString()} />
          <Stat label="All products" value={supplier.stats.totalProducts.toLocaleString()} />
          <Stat label="Purchase orders" value={supplier.stats.purchaseOrders.toLocaleString()} />
          <Stat label="Date added" value={formatDate(supplier.createdAt)} />
        </dl>
      </Card>

      <Card className="p-0">
        <div role="tablist" aria-label="Supplier" className="flex overflow-x-auto border-b border-border-subtle px-2">
          {TABS.map((t) => (
            <button
              key={t.id}
              id={`supplier-view-tab-${t.id}`}
              type="button"
              role="tab"
              aria-selected={t.id === tab}
              aria-controls={`supplier-view-panel-${t.id}`}
              tabIndex={t.id === tab ? 0 : -1}
              onClick={() => setTab(t.id)}
              onKeyDown={onTabKey}
              className={clsx(
                "relative flex min-h-12 shrink-0 items-center border-b-2 px-4 text-[13.5px] font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-brand-400",
                t.id === tab ? "border-brand-500 text-text-accent" : "border-transparent text-text-secondary hover:text-text-primary",
              )}
            >
              {t.label}
            </button>
          ))}
        </div>
        <div id={`supplier-view-panel-${tab}`} role="tabpanel" aria-labelledby={`supplier-view-tab-${tab}`} className="p-5">
          {tab === "details" && <DetailsTab supplier={supplier} />}
          {tab === "contacts" && (
            <div className="space-y-4">
              <InfoGroup title="Main contact">
                <Info label="Contact name" value={d.contactName} />
                <Info label="Phone" value={d.phone} />
                <Info label="Email" value={d.email} />
                <Info label="Fax" value={d.fax} />
              </InfoGroup>
              <h3 className="text-[14px] font-semibold text-text-primary">Contact persons</h3>
              <ContactPersons supplierId={supplier.id} canEdit={!supplier.mergedIntoId} />
            </div>
          )}
          {tab === "banking" && (
            <InfoGroup title="Banking details">
              <Info label="Bank name" value={d.bankName} />
              <Info label="Branch" value={d.bankBranch} />
              <Info label="Account number" value={d.bankAccountNumber} mono />
              <Info label="Account type" value={d.bankAccountType} />
              <Info label="EDI" value={d.ediEnabled ? "Enabled" : "Not enabled"} />
            </InfoGroup>
          )}
          {tab === "transactions" && <TransactionsTab supplierId={supplier.id} />}
          {tab === "notes" && (
            d.notes ? <p className="whitespace-pre-wrap text-[14px] text-text-primary">{d.notes}</p> : <EmptyState title="No notes recorded for this supplier." />
          )}
          {tab === "products" && <LinkedProducts supplierId={supplier.id} canLink={active} />}
        </div>
      </Card>

      <ConfirmDialog
        open={confirm !== null}
        title={confirm?.kind === "default" ? "Override default supplier?" : active ? "Make this supplier inactive?" : "Make this supplier active?"}
        body={
          confirm?.kind === "default"
            ? confirm.message
            : active
              ? `${d.name} can't be ordered from or received from while inactive${supplier.defaultFor.length ? `, and stops being the default supplier for ${supplier.defaultFor.join(", ")}` : ""}. Its history is kept.`
              : `${d.name} can be ordered from and received from again.`
        }
        confirmLabel={confirm?.kind === "default" ? "Yes, override" : active ? "Make inactive" : "Make active"}
        tone={confirm?.kind === "status" && active ? "danger" : "default"}
        loading={makeDefault.isPending || status.isPending}
        onConfirm={() => (confirm?.kind === "default" ? makeDefault.mutate(true) : status.mutate())}
        onCancel={() => setConfirm(null)}
      />
      {merging && asListed && (
        <MergeSuppliersDialog
          suppliers={activeSuppliers.data ?? []}
          initialDuplicate={asListed}
          onClose={() => setMerging(false)}
          onMerged={(kept) => {
            setMerging(false);
            showToast(`${d.name} merged into ${kept.name}.`, "success");
            navigate(`/app/pharmacy/suppliers/${kept.id}`);
          }}
        />
      )}
    </div>
  );
}

function DetailsTab({ supplier }: { supplier: SupplierView }) {
  const d = supplier.details;
  return (
    <div className="space-y-6">
      <InfoGroup title="Company information">
        <Info label="Full name" value={d.name} />
        <Info label="Short name" value={d.shortName} />
        <Info label="Supplier code" value={d.code} mono />
        <Info label="Supplier type" value={supplierTypeLabel(d.type)} />
        <Info label="Clinic" value={supplier.clinicName} />
        <Info label="Status" value={supplier.status === "ACTIVE" ? "Active" : "Inactive"} />
        <Info label="Date added" value={formatDateTime(supplier.createdAt)} />
        <Info label="EDI" value={d.ediEnabled ? "Enabled" : "Not enabled"} />
      </InfoGroup>
      <InfoGroup title="Addresses">
        <Info label="General / postal" value={addressText(d.generalAddress)} />
        <Info label="Physical" value={addressText(d.physicalAddress)} />
        <Info label="Payment" value={addressText(d.paymentAddress)} />
        <Info label="Fax" value={d.fax} />
      </InfoGroup>
      <InfoGroup title="Main contact">
        <Info label="Contact name" value={d.contactName} />
        <Info label="Phone" value={d.phone} />
        <Info label="Email" value={d.email} />
      </InfoGroup>
    </div>
  );
}

const isoDay = (date: Date) => `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;

// Tshwane's Transactions tab: the supplier's purchase orders in a date
// range (the last month to start with), then its latest deliveries.
function TransactionsTab({ supplierId }: { supplierId: string }) {
  const today = new Date();
  const monthAgo = new Date(today.getFullYear(), today.getMonth() - 1, today.getDate());
  const [from, setFrom] = useState(isoDay(monthAgo));
  const [to, setTo] = useState(isoDay(today));
  const [range, setRange] = useState({ from: isoDay(monthAgo), to: isoDay(today) });
  const orders = useQuery({
    queryKey: pharmacyKeys.suppliers.purchaseOrders(supplierId, range.from, range.to),
    queryFn: () => listSupplierPurchaseOrders(supplierId, range.from, range.to),
  });
  const invalid = !from || !to || to < from;

  return (
    <div className="space-y-6">
      <section>
        <h3 className="text-[14px] font-semibold text-text-primary">Purchase orders</h3>
        <div className="mt-3 flex flex-wrap items-end gap-3">
          <Input label="From" type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} />
          <Input label="To" type="date" value={to} min={from} onChange={(e) => setTo(e.target.value)} />
          <Button variant="secondary" disabled={invalid} onClick={() => setRange({ from, to })}>Search</Button>
        </div>
        <div className="mt-4">
          {orders.isError ? (
            <ErrorState message={describeError(orders.error)} onRetry={() => void orders.refetch()} />
          ) : orders.isLoading ? (
            <SkeletonRows rows={3} />
          ) : !orders.data?.length ? (
            <EmptyState title="No purchase orders in these dates" description="Try a wider date range." />
          ) : (
            <div className="overflow-x-auto rounded-lg border border-border-subtle">
              <table className="w-full min-w-[40rem] text-[13.5px]" aria-label="Purchase orders">
                <thead>
                  <tr className="border-b border-border-subtle text-left text-[11px] font-semibold uppercase tracking-wide text-text-secondary">
                    <th scope="col" className="px-4 py-2.5">Order no.</th>
                    <th scope="col" className="px-3 py-2.5">Clinic</th>
                    <th scope="col" className="px-3 py-2.5 text-right">Items</th>
                    <th scope="col" className="px-3 py-2.5 text-right">Cost</th>
                    <th scope="col" className="px-3 py-2.5">Date</th>
                    <th scope="col" className="px-4 py-2.5">Ordered by</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border-subtle">
                  {orders.data.map((po) => (
                    <tr key={po.id}>
                      <td className="px-4 py-2.5 font-mono">{po.poNumber}</td>
                      <td className="px-3 py-2.5">{po.clinicName}</td>
                      <td className="px-3 py-2.5 text-right tabular-nums">{po.items}</td>
                      <td className="px-3 py-2.5 text-right tabular-nums">{po.cost === null ? "—" : formatRand(po.cost)}</td>
                      <td className="px-3 py-2.5">{formatDateTime(po.orderedAt)}</td>
                      <td className="px-4 py-2.5">{po.orderedBy}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </section>
      <section>
        <h3 className="mb-3 text-[14px] font-semibold text-text-primary">Latest deliveries received</h3>
        <SupplierReceiptsList supplierId={supplierId} />
      </section>
    </div>
  );
}

const addressText = (a: Address) => [a.street, a.suburb, a.city, a.postalCode, a.country].filter(Boolean).join(", ") || null;

function InfoGroup({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section>
      <h3 className="text-[14px] font-semibold text-text-primary">{title}</h3>
      <dl className="mt-3 grid grid-cols-1 gap-x-8 gap-y-3 sm:grid-cols-2 lg:grid-cols-4">{children}</dl>
    </section>
  );
}

function Info({ label, value, mono }: { label: string; value: string | null | undefined; mono?: boolean }) {
  return (
    <div className="min-w-0">
      <dt className="text-[12.5px] text-text-secondary">{label}</dt>
      <dd className={clsx("mt-0.5 break-words text-[14px] text-text-primary", mono && "font-mono")}>{value || "—"}</dd>
    </div>
  );
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-lg border border-border-subtle px-4 py-3">
      <dt className="text-[12px] text-text-secondary">{label}</dt>
      <dd className="mt-0.5 text-[18px] font-semibold tabular-nums text-text-primary">{value}</dd>
    </div>
  );
}
