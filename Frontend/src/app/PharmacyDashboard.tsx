import { Link } from "react-router-dom";
import {
  AlertTriangle,
  ArrowRight,
  Building2,
  CalendarClock,
  ClipboardCheck,
  Clock,
  FileText,
  Package,
  Pill,
  ShieldCheck,
  ShoppingCart,
  Truck,
} from "lucide-react";
import type { Prescription } from "@/shared/api/pharmacy";
import { useDispensingQueue } from "@/pharmacy/dispensing/hooks/useDispensingQueue";
import { useFacilitySelection } from "@/pharmacy/lib/useFacilitySelection";
import { useStockDashboard } from "@/pharmacy/stock/stockQueries";
import "./role-dashboard.css";

// The pharmacist's counterpart to ClinicalDashboard: the pharmacy layout from
// dev-frontend (0295537) rebuilt on the real module, so every tile opens a
// screen that exists and every number comes from the server. These are the
// same three hooks the pharmacy pages use, which is deliberate — the counts
// share those pages' cache, and the stock-movement invalidation in
// pharmacy/lib/queryKeys already names them stale. Only the hooks and the
// shared API come in eagerly; pharmacyPages.tsx's page chunks stay lazy for
// the staff who never open the module.
//
// Setup-only screens (opening stock, CSV import, adding a product) are
// reached from inside the module rather than given a tile here.
const modules = [
  { title: "Dispensing queue", description: "Dispense the scripts waiting at this facility.", icon: Pill, path: "/app/pharmacy" },
  { title: "Stock on hand", description: "Search stock, adjust quantities and review lots.", icon: Package, path: "/app/pharmacy/stock" },
  { title: "Receive stock", description: "Book in a delivery against its supplier and invoice.", icon: Truck, path: "/app/pharmacy/receive" },
  { title: "Reorder", description: "Build a reorder sheet and raise a purchase order.", icon: ShoppingCart, path: "/app/pharmacy/reorder" },
  { title: "Suppliers", description: "Keep supplier details and their product links current.", icon: Building2, path: "/app/pharmacy/suppliers" },
  { title: "Stock ledger", description: "Trace every movement, receipt and reversal.", icon: FileText, path: "/app/pharmacy/ledger" },
  { title: "Stock counts", description: "Count stock and post the differences you find.", icon: ClipboardCheck, path: "/app/pharmacy/counts" },
  { title: "Schedule register", description: "The S5/S6 register of scheduled medicines.", icon: ShieldCheck, path: "/app/pharmacy/register" },
];

// Enough of the queue to see what the morning looks like; the heading's own
// link opens the full screen rather than growing this card without end.
const QUEUE_PREVIEW = 6;

function itemSummary(prescription: Prescription): string {
  const count = prescription.items.length;
  const items = `${count} item${count === 1 ? "" : "s"}`;
  return prescription.status === "PARTIALLY_DISPENSED" ? `${items} · part dispensed` : items;
}

export function PharmacyDashboard() {
  const { facilities, facilityId, isLoading: facilitiesLoading } = useFacilitySelection();
  const queue = useDispensingQueue(facilityId);
  const stock = useStockDashboard(facilityId);

  // Every pharmacy screen reads its facility from ?facilityId=, so carry this
  // dashboard's choice through instead of letting each page fall back to
  // whichever facility the server happens to return first.
  const withFacility = (path: string) => (facilityId ? `${path}?facilityId=${facilityId}` : path);

  const facilityName = facilities.find((facility) => facility.id === facilityId)?.name;
  const noFacility = !facilityId && !facilitiesLoading;

  // A tone is only earned once the counts are in: an amber tile reading "—"
  // claims a problem nobody has confirmed yet.
  const counts = stock.data;
  const stats = [
    { label: "To dispense", value: queue.data?.length, hint: "Scripts waiting in the queue", icon: Pill, tone: "" },
    {
      label: "Awaiting collection",
      value: counts?.awaitingCollectionCount,
      hint: "Dispensed, not yet collected",
      icon: Clock,
      tone: "",
    },
    {
      label: "Low or out of stock",
      value: counts && counts.lowCount + counts.outCount,
      hint: counts ? `${counts.lowCount} low · ${counts.outCount} out` : "Stock levels unavailable",
      icon: AlertTriangle,
      tone: counts ? (counts.outCount > 0 ? "critical" : "warning") : "",
    },
    {
      label: "Expiring or expired",
      value: counts && counts.expiringCount + counts.expiredCount,
      hint: counts ? `${counts.expiringCount} expiring soon · ${counts.expiredCount} expired` : "Expiry dates unavailable",
      icon: CalendarClock,
      tone: counts ? (counts.expiredCount > 0 ? "critical" : "warning") : "",
    },
  ];

  const waiting = queue.data ?? [];
  const preview = waiting.slice(0, QUEUE_PREVIEW);
  const queueSubtitle = [
    facilityName ? `Scripts waiting at ${facilityName}.` : "Scripts waiting to be dispensed.",
    waiting.length > QUEUE_PREVIEW ? `Showing ${QUEUE_PREVIEW} of ${waiting.length}.` : null,
  ]
    .filter(Boolean)
    .join(" ");

  return (
    <div className="role-dashboard-page">
      <div className="role-dashboard-header">
        <div>
          <div className="role-page-eyebrow">MEDICATION MANAGEMENT</div>
          <h1>Pharmacy Dashboard</h1>
          <p>Dispense prescriptions, keep stock accurate and manage pharmacy operations across the facility.</p>
        </div>
        <div className="role-header-icon"><Pill aria-hidden /></div>
      </div>
      <div className="role-stat-grid">
        {stats.map(({ label, value, hint, icon: Icon, tone }) => (
          <div className="role-stat-card" key={label}>
            <div className={`role-stat-icon ${tone}`}><Icon aria-hidden /></div>
            <div><span>{label}</span><strong>{value ?? "—"}</strong><small>{hint}</small></div>
          </div>
        ))}
      </div>
      <section className="role-section" aria-labelledby="pharmacy-modules-heading">
        <div className="role-section-header">
          <div><h2 id="pharmacy-modules-heading">Pharmacy Modules</h2><p>Select a pharmacy module to continue.</p></div>
        </div>
        <div className="role-module-grid">
          {modules.map(({ title, description, icon: Icon, path }) => (
            <Link key={title} className="role-module-card" to={withFacility(path)}>
              <div className="role-module-icon"><Icon aria-hidden /></div>
              <div className="role-module-content"><h3>{title}</h3><p>{description}</p></div>
              <div className="role-module-arrow"><ArrowRight aria-hidden /></div>
            </Link>
          ))}
        </div>
      </section>
      <section className="role-section" aria-labelledby="pharmacy-queue-heading">
        <div className="role-section-header">
          <div><h2 id="pharmacy-queue-heading">Dispensing queue</h2><p>{queueSubtitle}</p></div>
          <Link className="role-section-link" to={withFacility("/app/pharmacy")}>
            Open the queue <ArrowRight aria-hidden size={14} />
          </Link>
        </div>
        <div className="role-activity-card">
          {noFacility ? <p className="p-5">No facility is set up for this organisation yet.</p>
            : queue.isPending ? <p className="p-5">Loading the queue…</p>
            : queue.isError ? <p className="p-5" role="alert">Could not load the queue. <button type="button" onClick={() => queue.refetch()}>Try again</button></p>
            : preview.length === 0 ? <p className="p-5">Nothing is waiting to be dispensed.</p>
            : preview.map((entry) => (
              <Link className="role-activity-item" key={entry.id} to={withFacility("/app/pharmacy")}>
                <div className="role-activity-icon"><Pill aria-hidden /></div>
                <div><strong>{entry.patientName}</strong><span>{entry.patientMpi} · {itemSummary(entry)}</span></div>
                <small>Dispense →</small>
              </Link>
            ))}
        </div>
      </section>
    </div>
  );
}
