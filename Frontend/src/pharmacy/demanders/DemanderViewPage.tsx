import { useState, type KeyboardEvent, type ReactNode } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { ArrowLeft, Pencil, Power } from "lucide-react";
import { getDemander, setDemanderActive, type DemanderView } from "@/shared/api/pharmacyDemanders";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { ConfirmDialog } from "@/pharmacy/components/ConfirmDialog";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { formatDateTime } from "@/pharmacy/lib/format";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { formatRand } from "@/pharmacy/catalogue/catalogueRules";
import { AuthorisedItems } from "./AuthorisedItems";
import { DemanderIssues } from "./DemanderIssues";
import { UnitTypeBadge } from "./DemandersPage";
import { Info } from "./DemanderSteps";
import { AUTHORITIES, DAYS, DEMANDER_TYPES, FREQUENCIES, labelOf } from "./demanderForm";

type Tab = "overview" | "issues" | "items";
const TABS: Array<{ id: Tab; label: string }> = [
  { id: "overview", label: "Overview" },
  { id: "issues", label: "Issues" },
  { id: "items", label: "Authorised items" },
];

/** Tshwane's Demander Profile. */
export function DemanderViewPage() {
  const { demanderId = "" } = useParams();
  const demander = useQuery({ queryKey: pharmacyKeys.demanders.detail(demanderId), queryFn: () => getDemander(demanderId) });
  if (demander.isError) return <ErrorState message={describeError(demander.error)} onRetry={() => void demander.refetch()} />;
  if (!demander.data) return <SkeletonRows rows={8} />;
  return <DemanderViewBody demander={demander.data} />;
}

function DemanderViewBody({ demander }: { demander: DemanderView }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const [tab, setTab] = useState<Tab>("overview");
  const [confirming, setConfirming] = useState(false);
  const d = demander.details;

  const status = useMutation({
    mutationFn: () => setDemanderActive(demander.id, !demander.active),
    onSuccess: (view) => {
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.demanders.all });
      setConfirming(false);
      showToast(view.active ? `${d.name} is active again.` : `${d.name} is now inactive.`, "success");
    },
    onError: (error) => {
      setConfirming(false);
      showToast(describeError(error, "The status couldn't be changed."), "error");
    },
  });

  function onTabKey(event: KeyboardEvent<HTMLButtonElement>) {
    if (event.key !== "ArrowRight" && event.key !== "ArrowLeft") return;
    const i = TABS.findIndex((t) => t.id === tab);
    const next = TABS[(i + (event.key === "ArrowRight" ? 1 : TABS.length - 1)) % TABS.length];
    setTab(next.id);
    document.getElementById(`demander-tab-${next.id}`)?.focus();
  }

  return (
    <div>
      <Link to="/app/pharmacy/demanders" className="mb-3 inline-flex items-center gap-1.5 text-[13.5px] font-medium text-text-secondary hover:text-text-accent">
        <ArrowLeft className="size-4" aria-hidden />
        Demanders
      </Link>
      <Card className="mb-4 p-5">
        <div className="flex flex-col gap-4 lg:flex-row lg:items-start">
          <div className="min-w-0 flex-1">
            <h1 className="text-[22px] font-semibold tracking-tight text-text-primary">{d.name}</h1>
            <div className="mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-1.5 text-[13px] text-text-secondary">
              <span className="font-mono text-text-primary">{demander.code}</span>
              <UnitTypeBadge type={d.unitType} />
              <span className={clsx("rounded-full px-2 py-0.5 text-[12px] font-semibold", demander.active ? "bg-success-50 text-success-600" : "bg-ink-100 text-ink-600")}>
                {demander.active ? "Active" : "Inactive"}
              </span>
              <span>{demander.names.clinic}</span>
              {d.description && <span>· {d.description}</span>}
            </div>
          </div>
          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" icon={<Power className="size-4" aria-hidden />} onClick={() => setConfirming(true)}>
              {demander.active ? "Make inactive" : "Make active"}
            </Button>
            <Button icon={<Pencil className="size-4" aria-hidden />} onClick={() => navigate(`/app/pharmacy/demanders/${demander.id}/edit`)}>Edit</Button>
          </div>
        </div>
        <dl className="mt-5 grid grid-cols-2 gap-3 sm:grid-cols-4">
          <Stat label="Authorised items" value={demander.authorisedItems.toLocaleString()} />
          <Stat label="Bed count" value={d.bedCount === null ? "—" : String(d.bedCount)} />
          <Stat label="Cost centre" value={demander.costCentre?.accountNumber ?? "—"} />
          <Stat label="IP ranges" value={String(d.ipRanges.length)} />
        </dl>
      </Card>

      <div className="grid grid-cols-1 gap-4 xl:grid-cols-[1fr_20rem]">
        <Card className="p-0">
          <div role="tablist" aria-label="Demander" className="flex overflow-x-auto border-b border-border-subtle px-2">
            {TABS.map((t) => (
              <button
                key={t.id}
                id={`demander-tab-${t.id}`}
                type="button"
                role="tab"
                aria-selected={t.id === tab}
                aria-controls={`demander-panel-${t.id}`}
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
          <div id={`demander-panel-${tab}`} role="tabpanel" aria-labelledby={`demander-tab-${tab}`} className="p-5">
            {tab === "overview" && <Overview demander={demander} />}
            {tab === "issues" && <DemanderIssues demanderId={demander.id} />}
            {tab === "items" && <AuthorisedItems demanderId={demander.id} canEdit={demander.active} />}
          </div>
        </Card>
        <div className="space-y-4">
          <Card className="p-5">
            <h3 className="text-[14px] font-semibold text-text-primary">Clinic</h3>
            <p className="mt-1 text-[14px] text-text-primary">{demander.names.clinic}</p>
            <p className="text-[13px] text-text-secondary">Store: {demander.names.store}</p>
          </Card>
          <Card className="p-5">
            <h3 className="text-[14px] font-semibold text-text-primary">Cost centre</h3>
            {demander.costCentre ? (
              <dl className="mt-2 space-y-2">
                <Info label="Account" value={`${demander.costCentre.accountNumber} — ${demander.costCentre.name}`} />
                <Info label="Type" value={demander.costCentre.accountType} />
                <Info label="Financial year" value={demander.costCentre.financialYear} />
                <Info label="Annual budget" value={demander.costCentre.annualBudget === null ? null : formatRand(demander.costCentre.annualBudget)} />
              </dl>
            ) : (
              <p className="mt-1 text-[13px] text-text-secondary">Not set. Add one from Edit.</p>
            )}
          </Card>
          <p className="px-1 text-[12.5px] text-text-secondary">Added {formatDateTime(demander.createdAt)}.</p>
        </div>
      </div>

      <ConfirmDialog
        open={confirming}
        title={demander.active ? "Make this demander inactive?" : "Make this demander active?"}
        body={demander.active ? `${d.name} can't requisition stock while inactive. Its history is kept.` : `${d.name} can requisition stock again.`}
        confirmLabel={demander.active ? "Make inactive" : "Make active"}
        tone={demander.active ? "danger" : "default"}
        loading={status.isPending}
        onConfirm={() => status.mutate()}
        onCancel={() => setConfirming(false)}
      />
    </div>
  );
}

const yesNo = (on: boolean) => (on ? "On" : "Off");

function Overview({ demander }: { demander: DemanderView }) {
  const d = demander.details;
  const n = (value: number | null) => (value === null ? null : String(value));
  return (
    <div className="space-y-6">
      <Group title="Basic information">
        <Info label="Demander code" value={demander.code} />
        <Info label="Demander name" value={d.name} />
        <Info label="Description" value={d.description} />
        <Info label="Type" value={labelOf(DEMANDER_TYPES, d.type)} />
        <Info label="Authority" value={labelOf(AUTHORITIES, d.authority)} />
        <Info label="Level" value={d.level === null ? null : `Level ${d.level}`} />
        <Info label="Account no." value={d.accountNumber} />
        <Info label="Store" value={demander.names.store} />
        <Info label="Options" value={[d.dispensing && "Dispensing", d.useMax && "Use max"].filter(Boolean).join(", ") || null} />
      </Group>
      <Group title="Contact & service">
        <Info label="Contact person" value={d.contactName} />
        <Info label="Phone" value={d.phone} />
        <Info label="Fax" value={d.fax} />
        <Info label="Email" value={d.email} />
        <Info label="Beds" value={n(d.serviceBeds)} />
        <Info label="In-patients" value={n(d.inPatients)} />
        <Info label="Out-patients" value={n(d.outPatients)} />
        <Info label="Est. population" value={n(d.population)} />
        <Info label="PP" value={n(d.pp)} />
        <Info label="LT" value={n(d.lt)} />
      </Group>
      <Group title="Staff">
        <Info label="Head of unit" value={demander.names.headName} />
        <Info label="Head role" value={demander.names.headRole} />
        <Info label="No. of staff" value={String(demander.staffCount)} />
        <Info label="IP ranges" value={d.ipRanges.join(", ") || null} />
      </Group>
      <Group title="Requisition & stock settings">
        <Info label="Restrict to authorised items" value={yesNo(d.restrictItems)} />
        <Info label="Allow urgent requisitions" value={yesNo(d.allowUrgent)} />
        <Info label="Require pharmacist authorisation" value={yesNo(d.requireAuthorisation)} />
        <Info label="Demander-to-demander transfers" value={yesNo(d.transfersBetween)} />
        <Info label="Room stock (procedure deductions)" value={yesNo(d.roomStock)} />
        <Info label="Requisition frequency" value={labelOf(FREQUENCIES, d.requisitionFrequency)} />
        <Info label="Requisition day" value={labelOf(DAYS, d.requisitionDay)} />
        <Info label="Max requisition value" value={d.maxRequisitionValue === 0 ? "No limit" : formatRand(d.maxRequisitionValue)} />
      </Group>
      {d.notes && (
        <section>
          <h3 className="text-[14px] font-semibold text-text-primary">Notes</h3>
          <p className="mt-2 whitespace-pre-wrap text-[14px] text-text-primary">{d.notes}</p>
        </section>
      )}
    </div>
  );
}

function Group({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section>
      <h3 className="text-[14px] font-semibold text-text-primary">{title}</h3>
      <dl className="mt-3 grid grid-cols-1 gap-x-8 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">{children}</dl>
    </section>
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
