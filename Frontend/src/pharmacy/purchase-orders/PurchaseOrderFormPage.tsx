import { useEffect, useId, useMemo, useState } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ClipboardCopy, Eraser, ListPlus, PackagePlus, Sparkles } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { ApiError } from "@/shared/api/client";
import {
  checkVoucher,
  createPurchaseOrder,
  getPreviousOrder,
  getPurchaseOrder,
  getPurchaseOrderForm,
  searchOrderProducts,
  updatePurchaseOrder,
  type OrderProduct,
  type PurchaseOrderDetail,
} from "@/shared/api/pharmacyPurchaseOrders";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { ChoiceChips } from "@/shared/components/ChoiceChips";
import { Input } from "@/shared/components/Input";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { StatusPill } from "@/shared/components/StatusPill";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { SkeletonRows } from "@/pharmacy/components/SkeletonRows";
import { StaleNotice } from "@/pharmacy/components/StaleNotice";
import { describeError } from "@/pharmacy/lib/problem";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";
import { useAttemptKey } from "@/pharmacy/lib/useAttemptKey";
import { useUnsavedChangesGuard } from "@/pharmacy/lib/useUnsavedChangesGuard";
import { OrderLinesEditor } from "./OrderLinesEditor";
import { ProductPickerDialog } from "./ProductPickerDialog";
import { ORDER_TYPES, ORDER_TYPE_LABEL, formatRands } from "./purchaseOrderLabels";
import {
  blankForm,
  formFromDetail,
  isoToday,
  lineFromProduct,
  toPayload,
  totals,
  validate,
  type PurchaseOrderForm,
  type Problems,
} from "./purchaseOrderForm";

const NO_PROBLEMS: Problems = { messages: [], lines: {} };

function enteredAnything(form: PurchaseOrderForm): boolean {
  return form.lines.length > 0 || !!(form.orderType || form.costCentreId || form.voucherNumber.trim() || form.expectedDelivery
    || form.charges.trim() || form.notes.trim());
}

/** New purchase order, or a draft being finished (Tshwane's Add / Edit Purchase Order). */
export function PurchaseOrderFormPage() {
  const { orderId } = useParams<{ orderId: string }>();
  const existing = useQuery({
    queryKey: pharmacyKeys.purchaseOrders.detail(orderId ?? ""),
    queryFn: () => getPurchaseOrder(orderId as string),
    enabled: !!orderId,
  });
  if (orderId && existing.isLoading) return <Card className="p-0"><SkeletonRows rows={6} /></Card>;
  if (orderId && existing.isError) return <ErrorState message={describeError(existing.error)} onRetry={() => void existing.refetch()} />;
  const order = existing.data;
  if (order && (order.status !== "DRAFT" || !order.actions.canEdit)) {
    return <CannotEdit order={order} />;
  }
  return <PurchaseOrderEditor key={order?.version ?? "new"} draft={order ?? null} />;
}

/** Why this order can't be changed here: it has moved on, someone else raised it, or the person may only view. */
function CannotEdit({ order }: { order: PurchaseOrderDetail }) {
  const { user } = useAuth();
  const reason = order.status !== "DRAFT"
    ? `${order.number} has been sent for approval and can't be edited here.`
    : order.createdBy !== user?.id
      ? `${order.number} is ${order.createdByName}'s draft. Only the person who raised a draft can change it or send it for approval.`
      : `You can view ${order.number} but not change it.`;
  return (
    <Card className="p-6 text-[14px]">
      {reason}{" "}
      <Link className="font-semibold text-text-accent hover:underline" to={`/app/pharmacy/purchase-orders/${order.id}`}>Open it</Link>
    </Card>
  );
}

function PurchaseOrderEditor({ draft }: { draft: PurchaseOrderDetail | null }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const { user } = useAuth();
  const [searchParams] = useSearchParams();
  const attempt = useAttemptKey();
  const notesId = useId();
  const today = isoToday();

  const initial = draft ? formFromDetail(draft) : blankForm(searchParams.get("facilityId") ?? "");
  const [form, setForm] = useState<PurchaseOrderForm>(initial);
  const [saved, setSaved] = useState(JSON.stringify(initial));
  const [version, setVersion] = useState(draft?.version ?? 0);
  const [problems, setProblems] = useState<Problems>(NO_PROBLEMS);
  const [stale, setStale] = useState<string | null>(null);
  const [pickerOpen, setPickerOpen] = useState(false);
  const [busy, setBusy] = useState<string | null>(null);
  const [voucherTaken, setVoucherTaken] = useState(false);
  // A new order fills in the clinic and its default supplier by itself; only what the person enters counts as a change.
  const changed = draft ? JSON.stringify(form) !== saved : enteredAnything(form);
  useUnsavedChangesGuard(changed, "You have unsaved changes to this purchase order. Leave without saving?");

  const options = useQuery({ queryKey: pharmacyKeys.purchaseOrders.form(""), queryFn: () => getPurchaseOrderForm(), staleTime: 5 * 60_000 });
  const clinicOptions = useQuery({
    queryKey: pharmacyKeys.purchaseOrders.form(form.facilityId),
    queryFn: () => getPurchaseOrderForm(form.facilityId),
    enabled: !!form.facilityId,
  });
  const clinic = clinicOptions.data?.clinic ?? null;
  // A closed clinic keeps its orders (the list still shows them) but can't raise new ones.
  const clinics = useMemo(() => (options.data?.clinics ?? []).filter((c) => c.active), [options.data]);
  const supplier = clinic?.suppliers.find((s) => s.id === form.supplierId) ?? null;
  const supplierName = supplier?.name ?? draft?.supplier.name ?? "";

  // A new order opens on the person's own clinic, then the clinic's default supplier.
  useEffect(() => {
    if (draft || form.facilityId || clinics.length === 0) return;
    const home = clinics.find((c) => c.home) ?? clinics[0];
    setForm((current) => ({ ...current, facilityId: home.id }));
  }, [draft, form.facilityId, clinics]);
  useEffect(() => {
    if (draft || form.supplierId || !clinic) return;
    const preferred = clinic.suppliers.find((s) => s.isDefault);
    if (preferred) setForm((current) => (current.supplierId ? current : { ...current, supplierId: preferred.id }));
  }, [draft, form.supplierId, clinic]);

  // "Already used" while typing; saving checks again on the server. An answer
  // for a voucher that has since been retyped is ignored, so a slow reply
  // can't overwrite a newer one.
  useEffect(() => {
    const voucher = form.voucherNumber.trim();
    if (!voucher) return setVoucherTaken(false);
    let current = true;
    const timer = window.setTimeout(() => {
      checkVoucher(voucher, draft?.id)
        .then((r) => current && setVoucherTaken(!r.available))
        .catch(() => current && setVoucherTaken(false));
    }, 400);
    return () => {
      current = false;
      window.clearTimeout(timer);
    };
  }, [form.voucherNumber, draft?.id]);

  const save = useMutation({
    mutationFn: (submit: boolean) => {
      const payload = toPayload(form, submit);
      return draft
        ? updatePurchaseOrder(draft.id, { ...payload, version })
        : createPurchaseOrder({ ...payload, requestId: attempt.keyFor(payload) });
    },
    onSuccess: (detail, submit) => {
      attempt.settle();
      void queryClient.invalidateQueries({ queryKey: pharmacyKeys.purchaseOrders.all });
      setSaved(JSON.stringify(form));
      setVersion(detail.version);
      if (submit) {
        showToast(`${detail.number} sent for approval.`, "success");
        navigate(`/app/pharmacy/purchase-orders/${detail.id}`, { replace: true });
      } else {
        showToast(`${detail.number} saved as a draft.`, "success");
        if (!draft) navigate(`/app/pharmacy/purchase-orders/${detail.id}/edit`, { replace: true });
      }
    },
    onError: (error) => {
      attempt.settle(error);
      if (error instanceof ApiError && error.fieldErrors?.conflict === "stale") return setStale(error.message);
      setProblems({ messages: [describeError(error, "The purchase order couldn't be saved.")], lines: {} });
    },
  });

  async function reload() {
    if (!draft) return;
    const fresh = await queryClient.fetchQuery({ queryKey: pharmacyKeys.purchaseOrders.detail(draft.id), queryFn: () => getPurchaseOrder(draft.id) });
    const next = formFromDetail(fresh);
    setForm(next);
    setSaved(JSON.stringify(next));
    setVersion(fresh.version);
    setStale(null);
  }

  function send(forApproval: boolean) {
    const found = validate(form, clinic?.accountRequired ?? false, forApproval, today);
    if (voucherTaken) found.messages.push(`Voucher ${form.voucherNumber.trim()} is already used on another order.`);
    setProblems(found);
    if (found.messages.length === 0) save.mutate(forApproval);
  }

  function addProducts(products: OrderProduct[], packsByProduct?: Map<string, number>) {
    setForm((current) => {
      const have = new Set(current.lines.map((l) => l.productId));
      const added = products.filter((p) => !have.has(p.productId)).map((p) => lineFromProduct(p, packsByProduct?.get(p.productId)));
      return { ...current, lines: [...current.lines, ...added] };
    });
  }

  async function addBelowMinimum() {
    setBusy("below");
    try {
      const found: OrderProduct[] = [];
      for (let page = 0; page < 10; page++) {
        const result = await searchOrderProducts({
          facilityId: form.facilityId, supplierId: form.supplierId || undefined, orderType: form.orderType || undefined,
          belowMinimumOnly: true, page, size: 50,
        });
        found.push(...result.items);
        if (!result.hasMore) break;
      }
      const have = new Set(form.lines.map((l) => l.productId));
      const fresh = found.filter((p) => !have.has(p.productId));
      addProducts(fresh);
      showToast(fresh.length === 0 ? "Nothing else is below this clinic's minimum." : `Added ${fresh.length} product${fresh.length === 1 ? "" : "s"} below the minimum.`, fresh.length === 0 ? "info" : "success");
    } catch (error) {
      showToast(describeError(error), "error");
    } finally {
      setBusy(null);
    }
  }

  async function copyPrevious() {
    setBusy("previous");
    try {
      const previous = await getPreviousOrder(form.facilityId, form.supplierId);
      if (!previous) {
        showToast(`No earlier order to ${supplierName}.`, "info");
        return;
      }
      const have = new Set(form.lines.map((l) => l.productId));
      const fresh = previous.lines.filter((l) => !have.has(l.product.productId));
      addProducts(fresh.map((l) => l.product), new Map(fresh.map((l) => [l.product.productId, l.packs])));
      showToast(`Copied ${fresh.length} product${fresh.length === 1 ? "" : "s"} from ${previous.number}.`, "success");
    } catch (error) {
      showToast(describeError(error), "error");
    } finally {
      setBusy(null);
    }
  }

  function fillSuggested() {
    setForm((current) => ({
      ...current,
      lines: current.lines.map((line) => (line.suggestedPacks && line.suggestedPacks > 0 ? { ...line, packs: String(line.suggestedPacks) } : line)),
    }));
  }

  const sums = totals(form);
  const onOrder = useMemo(() => new Set(form.lines.map((l) => l.productId)), [form.lines]);
  const ready = !!form.facilityId && !!form.supplierId;
  const accountLabel = clinic?.accountRequired === false ? "Account (not used by this clinic)" : "Account";
  return (
    <div className="pb-4">
      <p className="mb-1.5 text-[13px]">
        <Link to="/app/pharmacy/purchase-orders" className="text-text-accent hover:underline">Purchase orders</Link>
        <span className="text-text-secondary"> / {draft ? draft.number : "New"}</span>
      </p>
      <PageHeader
        title={draft ? `Draft ${draft.number}` : "New purchase order"}
        description="Order stock from a supplier. It's numbered when you first save it, and a pharmacist approves it before it goes out."
        action={<StatusPill tone="neutral">{changed ? "Unsaved changes" : draft ? "Draft saved" : "Not saved yet"}</StatusPill>}
      />
      {stale && <StaleNotice message={stale} onReload={() => void reload()} />}
      {problems.messages.length > 0 && (
        <div role="alert" className="mb-4 rounded-lg border border-danger-500/40 bg-critical-50 px-4 py-3 text-[13.5px] text-critical-600">
          <ul className="list-disc pl-5">{problems.messages.map((p) => <li key={p}>{p}</li>)}</ul>
        </div>
      )}

      <Card className="mb-4 p-5 sm:p-6">
        <h2 className="mb-4 text-[15px] font-semibold text-text-primary">Order</h2>
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3">
          {draft ? (
            <div>
              <p className="mb-1.5 text-[13px] font-medium text-text-primary">Clinic</p>
              <p className="flex min-h-11 items-center text-[14px]">{draft.clinic}</p>
            </div>
          ) : (
            <Select
              label="Clinic"
              required
              value={form.facilityId}
              disabled={form.lines.length > 0}
              hint={form.lines.length > 0 ? "Remove the products to order for another clinic." : clinics.length === 1 ? "The clinic you work at." : undefined}
              onChange={(e) => setForm({ ...blankForm(e.target.value), orderType: form.orderType })}
              options={clinics.map((c) => ({ value: c.id, label: c.home ? `${c.name} (your clinic)` : c.name }))}
            />
          )}
          <Select
            label="Supplier"
            required
            value={form.supplierId}
            disabled={!form.facilityId || clinicOptions.isLoading}
            hint={clinic && clinic.suppliers.length === 0 ? "This clinic has no active suppliers. Add one under Distributors › Suppliers." : supplier?.isDefault ? "The clinic's default supplier." : undefined}
            onChange={(e) => setForm({ ...form, supplierId: e.target.value })}
            placeholder="Choose the supplier"
            options={(clinic?.suppliers ?? []).map((s) => ({ value: s.id, label: `${s.name}${s.code ? ` · ${s.code}` : ""}${s.isDefault ? " (default)" : ""}` }))}
          />
          <ChoiceChips
            label="Order type"
            required
            value={form.orderType}
            onChange={(value) => setForm({ ...form, orderType: value })}
            options={ORDER_TYPES.map((t) => ({ value: t, label: ORDER_TYPE_LABEL[t] }))}
            hint="Needed before it's sent for approval."
          />
          <Select
            label={accountLabel}
            required={clinic?.accountRequired}
            value={form.costCentreId}
            disabled={!clinic}
            hint={clinic?.accountRequired && clinic.accounts.length === 0 ? "This clinic has no active accounts. Add one under Settings › Accounts & cost centres." : undefined}
            placeholder="Choose the account"
            onChange={(e) => setForm({ ...form, costCentreId: e.target.value })}
            options={[
              // Where accounts are optional, "No account" is a real choice, so one picked by mistake can be cleared.
              ...(clinic?.accountRequired ? [] : [{ value: "", label: "No account" }]),
              ...(clinic?.accounts ?? []).map((a) => ({ value: a.id, label: a.label })),
            ]}
          />
          <Input label="Expected delivery" type="date" min={today} value={form.expectedDelivery} onChange={(e) => setForm({ ...form, expectedDelivery: e.target.value })} />
          <Input
            label="Voucher number"
            value={form.voucherNumber}
            maxLength={40}
            placeholder="Optional now, needed to approve"
            error={voucherTaken ? "Already used on another order." : undefined}
            hint={!voucherTaken && form.voucherNumber.trim() ? "Not used on any other order." : undefined}
            onChange={(e) => setForm({ ...form, voucherNumber: e.target.value })}
          />
          <Input
            label="Delivery and other charges (R)"
            inputMode="decimal"
            value={form.charges}
            placeholder="0.00"
            onChange={(e) => setForm({ ...form, charges: e.target.value.replace(/[^\d.]/g, "") })}
          />
          <div>
            <p className="mb-1.5 text-[13px] font-medium text-text-primary">Ordered by</p>
            <p className="flex min-h-11 items-center text-[14px]">
              {draft?.createdByName ?? `${user?.firstName ?? ""} ${user?.lastName ?? ""}`}
              {!draft && <span className="ml-1.5 text-[12.5px] text-text-secondary">(you)</span>}
            </p>
          </div>
          <div className="flex flex-col gap-1.5 md:col-span-2 xl:col-span-3">
            <label htmlFor={notesId} className="text-[13px] font-medium text-text-primary">Notes for the supplier</label>
            <textarea
              id={notesId}
              rows={2}
              maxLength={1000}
              value={form.notes}
              onChange={(e) => setForm({ ...form, notes: e.target.value })}
              placeholder="Delivery instructions, contact person… printed and emailed with the order"
              className="w-full rounded-lg border border-border-strong bg-surface-raised px-3.5 py-2.5 text-[14px] text-text-primary focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-400/40"
            />
          </div>
        </div>
      </Card>

      <Card className="mb-4 p-5 sm:p-6">
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-[15px] font-semibold text-text-primary">Products · {form.lines.length}</h2>
          <div className="flex flex-wrap gap-2">
            <Button size="md" icon={<PackagePlus className="size-4" aria-hidden />} disabled={!ready} onClick={() => setPickerOpen(true)}>Add products</Button>
            <Button size="md" variant="secondary" icon={<ListPlus className="size-4" aria-hidden />} disabled={!ready} loading={busy === "below"} onClick={() => void addBelowMinimum()}>Add everything below minimum</Button>
            <Button size="md" variant="secondary" icon={<ClipboardCopy className="size-4" aria-hidden />} disabled={!ready} loading={busy === "previous"} onClick={() => void copyPrevious()}>Copy last order</Button>
            <Button size="md" variant="ghost" icon={<Sparkles className="size-4" aria-hidden />} disabled={form.lines.length === 0} onClick={fillSuggested}>Fill suggested packs</Button>
            <Button size="md" variant="ghost" icon={<Eraser className="size-4" aria-hidden />} disabled={form.lines.length === 0} onClick={() => setForm({ ...form, lines: [] })}>Clear</Button>
          </div>
        </div>
        {!ready ? (
          <p className="text-[13.5px] text-text-secondary">Choose the clinic and the supplier first; the clinic's stock levels show beside each product.</p>
        ) : form.lines.length === 0 ? (
          <EmptyState
            icon={PackagePlus}
            title="No products yet"
            description="Add products one by one, add everything below the clinic's minimum, or copy the last order to this supplier."
          />
        ) : (
          <OrderLinesEditor lines={form.lines} problems={problems.lines} onChange={(update) => setForm((current) => ({ ...current, lines: update(current.lines) }))} />
        )}
      </Card>

      <Card className="sticky bottom-3 z-10 flex flex-wrap items-center justify-between gap-4 p-5 shadow-lg">
        <dl className="flex flex-wrap gap-x-8 gap-y-2">
          <div><dt className="text-[12px] text-text-secondary">Lines</dt><dd className="text-[18px] font-semibold tabular-nums">{sums.lines}</dd></div>
          <div><dt className="text-[12px] text-text-secondary">Units</dt><dd className="text-[18px] font-semibold tabular-nums">{sums.units.toLocaleString("en-US")}</dd></div>
          <div><dt className="text-[12px] text-text-secondary">Products</dt><dd className="text-[18px] font-semibold tabular-nums">{formatRands(sums.subtotal)}</dd></div>
          <div><dt className="text-[12px] text-text-secondary">Charges</dt><dd className="text-[18px] font-semibold tabular-nums">{formatRands(sums.charges)}</dd></div>
          <div><dt className="text-[12px] text-text-secondary">Order total</dt><dd className="text-[18px] font-semibold tabular-nums text-text-accent">{formatRands(sums.total)}</dd></div>
        </dl>
        <div className="flex flex-col items-end gap-1.5">
          <div className="flex flex-wrap gap-3">
            <Button variant="secondary" loading={save.isPending && save.variables === false} disabled={save.isPending} onClick={() => send(false)}>Save draft</Button>
            <Button loading={save.isPending && save.variables === true} disabled={save.isPending} onClick={() => send(true)}>Send for approval</Button>
          </div>
          <p className="text-[12.5px] text-text-secondary">Registered pharmacists at the clinic are emailed to approve it.</p>
        </div>
      </Card>

      {ready && options.data && (
        <ProductPickerDialog
          open={pickerOpen}
          facilityId={form.facilityId}
          supplierId={form.supplierId}
          supplierName={supplierName}
          orderType={form.orderType}
          lookups={options.data}
          onOrder={onOrder}
          onAdd={(products) => {
            addProducts(products);
            setPickerOpen(false);
            showToast(`Added ${products.length} product${products.length === 1 ? "" : "s"}.`, "success");
          }}
          onClose={() => setPickerOpen(false)}
        />
      )}
    </div>
  );
}
