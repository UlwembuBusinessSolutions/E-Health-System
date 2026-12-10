import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowLeftRight, Check, PackageCheck, Plus, Send, Truck } from "lucide-react";
import { createStockTransfer, listStockTransfers, listTransferFacilities, approveStockTransfer, receiveStockTransfer, type StockTransfer } from "@/shared/api/pharmacyTransfers";
import { listStock, type StockRow } from "@/shared/api/pharmacyStock";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { Input } from "@/shared/components/Input";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { useToast } from "@/shared/components/toast/ToastProvider";
import { useFacilitySelection } from "@/pharmacy/lib/useFacilitySelection";
import { describeError } from "@/pharmacy/lib/problem";
import { EmptyState } from "@/pharmacy/components/EmptyState";
import { ErrorState } from "@/pharmacy/components/ErrorState";
import { formatDateTime } from "@/pharmacy/lib/format";

interface DraftLine { productId: string; quantity: number }
interface ReceiveDraft { received: string; damaged: string; note: string }

const STATUS_LABEL: Record<StockTransfer["status"], string> = {
  PENDING_APPROVAL: "Awaiting authorisation",
  IN_TRANSIT: "Approved · in transit",
  RECEIVED: "Received",
};

function initialReceiptDraft(transfer: StockTransfer): Record<string, ReceiveDraft> {
  return Object.fromEntries(transfer.lines.flatMap((line) => line.allocations.map((allocation) => [allocation.allocationId, {
    received: String(allocation.dispatchedQuantity), damaged: "0", note: "",
  }])));
}

export function InterFacilityTransfersPage() {
  const { facilities, facilityId, selectFacility, isLoading: facilitiesLoading } = useFacilitySelection();
  const { showToast } = useToast();
  const queryClient = useQueryClient();
  const [destinationFacilityId, setDestinationFacilityId] = useState("");
  const [reason, setReason] = useState("");
  const [draftLines, setDraftLines] = useState<DraftLine[]>([]);
  const [productToAdd, setProductToAdd] = useState("");
  const [quantityToAdd, setQuantityToAdd] = useState("1");
  const [receiveDrafts, setReceiveDrafts] = useState<Record<string, Record<string, ReceiveDraft>>>({});
  const [formError, setFormError] = useState<string | null>(null);

  const stockQuery = useQuery({
    queryKey: ["stock-transfer-source", facilityId],
    queryFn: () => listStock({ facilityId, page: 0, size: 100 }),
    enabled: !!facilityId,
  });
  const transfersQuery = useQuery({
    queryKey: ["pharmacy-transfers", facilityId],
    queryFn: () => listStockTransfers(facilityId),
    enabled: !!facilityId,
    refetchInterval: 10000,
  });
  const destinationFacilitiesQuery = useQuery({
    queryKey: ["pharmacy-transfer-facilities", facilityId],
    queryFn: () => listTransferFacilities(facilityId),
    enabled: !!facilityId,
    staleTime: 5 * 60_000,
  });
  const products: StockRow[] = (stockQuery.data?.items ?? []).filter((row) => !row.serialTracked && !row.archived && row.available > 0);
  const selectedProduct = products.find((product) => product.productId === productToAdd);
  const availableDestinations = destinationFacilitiesQuery.data ?? [];

  const createMutation = useMutation({
    mutationFn: createStockTransfer,
    onSuccess: async (transfer) => {
      setDraftLines([]); setReason(""); setDestinationFacilityId(""); setFormError(null);
      await queryClient.invalidateQueries({ queryKey: ["pharmacy-transfers", facilityId] });
      showToast(`Transfer ${transfer.transferNumber} submitted for authorisation.`, "success");
    },
    onError: (error) => setFormError(describeError(error, "Couldn't create the stock transfer.")),
  });
  const approveMutation = useMutation({
    mutationFn: approveStockTransfer,
    onSuccess: async (transfer) => {
      await queryClient.invalidateQueries({ queryKey: ["pharmacy-transfers"] });
      await queryClient.invalidateQueries({ queryKey: ["stock-transfer-source"] });
      showToast(`${transfer.transferNumber} approved and dispatched using FEFO batches.`, "success");
    },
    onError: (error) => showToast(describeError(error, "Couldn't approve and dispatch this transfer."), "error"),
  });
  const receiveMutation = useMutation({
    mutationFn: ({ id, drafts }: { id: string; drafts: Record<string, ReceiveDraft> }) => {
      const transfer = transfersQuery.data?.find((item) => item.id === id);
      if (!transfer) throw new Error("Transfer details are no longer available.");
      return receiveStockTransfer(id, {
        receivingFacilityId: facilityId,
        lines: transfer.lines.flatMap((line) => line.allocations.map((allocation) => {
          const draft = drafts[allocation.allocationId];
          return {
            allocationId: allocation.allocationId,
            receivedQuantity: Number(draft?.received ?? allocation.dispatchedQuantity),
            damagedQuantity: Number(draft?.damaged ?? 0),
            varianceNote: draft?.note.trim() || undefined,
          };
        })),
      });
    },
    onSuccess: async (transfer) => {
      setFormError(null);
      await queryClient.invalidateQueries({ queryKey: ["pharmacy-transfers"] });
      await queryClient.invalidateQueries({ queryKey: ["stock-transfer-source"] });
      await queryClient.invalidateQueries({ queryKey: ["stock"] });
      showToast(`${transfer.transferNumber} received. Stock and variances have been recorded.`, "success");
    },
    onError: (error) => showToast(describeError(error, "Couldn't record the transfer receipt."), "error"),
  });

  function addLine() {
    const quantity = Number(quantityToAdd);
    if (!selectedProduct || !Number.isInteger(quantity) || quantity <= 0) {
      setFormError("Choose a stocked product and enter a whole quantity greater than zero."); return;
    }
    if (draftLines.some((line) => line.productId === selectedProduct.productId)) {
      setFormError("That product is already on this transfer."); return;
    }
    if (quantity > selectedProduct.available) {
      setFormError(`Only ${selectedProduct.available} ${selectedProduct.baseUnit.toLowerCase()} are available at this facility.`); return;
    }
    setDraftLines((lines) => [...lines, { productId: selectedProduct.productId, quantity }]);
    setProductToAdd(""); setQuantityToAdd("1"); setFormError(null);
  }

  function submitTransfer() {
    if (!facilityId) { setFormError("Choose the sending clinic."); return; }
    if (!destinationFacilityId) { setFormError("Choose a receiving clinic."); return; }
    if (destinationFacilityId === facilityId) { setFormError("Choose a receiving clinic different from the sending clinic."); return; }
    if (!reason.trim()) { setFormError("Enter a reason for this transfer."); return; }
    let lines = draftLines;
    if (selectedProduct && !draftLines.some((line) => line.productId === selectedProduct.productId)) {
      const quantity = Number(quantityToAdd);
      if (!Number.isInteger(quantity) || quantity <= 0) {
        setFormError("Enter a whole quantity greater than zero for the selected product."); return;
      }
      if (quantity > selectedProduct.available) {
        setFormError(`Only ${selectedProduct.available} ${selectedProduct.baseUnit.toLowerCase()} are available at this facility.`); return;
      }
      lines = [...draftLines, { productId: selectedProduct.productId, quantity }];
    }
    if (lines.length === 0) {
      setFormError("Choose a stocked product and quantity, then select Add product."); return;
    }
    setFormError(null);
    createMutation.mutate({ sourceFacilityId: facilityId, destinationFacilityId, reason: reason.trim(), lines });
  }

  function receiptDraftFor(transfer: StockTransfer) {
    return receiveDrafts[transfer.id] ?? initialReceiptDraft(transfer);
  }

  function updateReceipt(transfer: StockTransfer, allocationId: string, update: Partial<ReceiveDraft>) {
    setReceiveDrafts((current) => ({
      ...current,
      [transfer.id]: {
        ...(current[transfer.id] ?? initialReceiptDraft(transfer)),
        [allocationId]: { ...(current[transfer.id]?.[allocationId] ?? initialReceiptDraft(transfer)[allocationId]), ...update },
      },
    }));
  }

  return (
    <div>
      <PageHeader title="Inter-facility transfers" description="Request stock from another clinic, authorise FEFO batch dispatch, then confirm what arrived." />

      <Card className="mb-5 grid grid-cols-1 gap-4 p-4 sm:grid-cols-2">
        <Select label="Sending / receiving clinic" value={facilityId} onChange={(event) => selectFacility(event.target.value)}
          options={facilities.map((facility) => ({ value: facility.id, label: facility.name }))} />
        <p className="m-0 self-end pb-2 text-[13px] text-text-secondary">Choose a clinic to create outgoing transfers or receive incoming transfers.</p>
      </Card>

      <Card className="mb-6 p-5">
        <h2 className="m-0 text-[17px] font-semibold text-text-primary">Initiate a transfer</h2>
        <p className="mb-4 mt-1 text-[13px] text-text-secondary">Available, unexpired stock is checked again when an authoriser approves.</p>
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          <Select label="Receiving clinic" value={destinationFacilityId} onChange={(event) => setDestinationFacilityId(event.target.value)}
            options={[{ value: "", label: destinationFacilitiesQuery.isLoading ? "Loading clinics…" : "Select a clinic" }, ...availableDestinations.map((facility) => ({ value: facility.id, label: facility.name }))]} />
          <Input label="Reason for transfer" required maxLength={500} value={reason} onChange={(event) => setReason(event.target.value)} placeholder="e.g. Support an urgent shortage" />
        </div>
        <div className="mt-4 grid grid-cols-1 items-end gap-3 sm:grid-cols-[1fr_10rem_auto]">
          <Select label="Product in sending clinic stock" value={productToAdd} onChange={(event) => setProductToAdd(event.target.value)}
            options={[{ value: "", label: stockQuery.isLoading ? "Loading stock…" : "Select a product" }, ...products.map((product) => ({ value: product.productId, label: `${product.displayName} · ${product.available} ${product.baseUnit.toLowerCase()} available` }))]} />
          <Input label="Quantity" type="number" min={1} step={1} value={quantityToAdd} onChange={(event) => setQuantityToAdd(event.target.value)} />
          <Button variant="secondary" onClick={addLine} icon={<Plus className="size-4" aria-hidden />}>Add product</Button>
        </div>
        <p className="mb-0 mt-2 text-[12px] text-text-secondary">Select Add product to add this item to the transfer, or submit with it selected to include it automatically.</p>
        {products.length === 0 && !stockQuery.isLoading && <p className="mt-2 text-[12.5px] text-text-secondary">No non-serialized products with available stock at this clinic can be transferred.</p>}
        {draftLines.length > 0 && (
          <div className="mt-4 overflow-x-auto rounded-xl border border-border-subtle">
            <table className="w-full min-w-[34rem] text-left text-[13px]">
              <thead><tr className="border-b border-border-subtle bg-surface-sunken text-[11px] uppercase text-text-secondary"><th className="px-3 py-2">Product</th><th className="px-3 py-2">Requested quantity</th><th className="px-3 py-2"><span className="sr-only">Remove</span></th></tr></thead>
              <tbody className="divide-y divide-border-subtle">
                {draftLines.map((line) => {
                  const product = products.find((item) => item.productId === line.productId);
                  return <tr key={line.productId}><td className="px-3 py-2.5 font-medium">{product?.displayName ?? line.productId}</td><td className="px-3 py-2.5">{line.quantity} {product?.baseUnit.toLowerCase()}</td><td className="px-3 py-2.5 text-right"><Button variant="ghost" onClick={() => setDraftLines((current) => current.filter((item) => item.productId !== line.productId))}>Remove</Button></td></tr>;
                })}
              </tbody>
            </table>
          </div>
        )}
        {formError && <p role="alert" className="mt-3 text-[13px] text-danger-600">{formError}</p>}
        <div className="mt-4 flex justify-end"><Button variant="primary" disabled={facilitiesLoading || !facilityId || createMutation.isPending} loading={createMutation.isPending} onClick={submitTransfer} icon={<Send className="size-4" aria-hidden />}>Submit for authorisation</Button></div>
      </Card>

      <div className="mb-3 flex items-center gap-2"><ArrowLeftRight className="size-5 text-brand-700" aria-hidden /><h2 className="m-0 text-[17px] font-semibold text-text-primary">Transfers for {facilities.find((facility) => facility.id === facilityId)?.name ?? "this clinic"}</h2></div>
      {transfersQuery.isError ? <ErrorState message={describeError(transfersQuery.error, "Transfers couldn't be loaded.")} onRetry={() => void transfersQuery.refetch()} />
        : transfersQuery.isLoading ? <Card className="p-5 text-[13px] text-text-secondary">Loading transfers…</Card>
        : (transfersQuery.data ?? []).length === 0 ? <Card className="p-5"><EmptyState icon={Truck} title="No transfers yet" description="Transfers sent from or received by this clinic will appear here." /></Card>
        : <div className="flex flex-col gap-4">{transfersQuery.data?.map((transfer) => <TransferCard key={transfer.id} transfer={transfer} facilityId={facilityId} receiptDraft={receiptDraftFor(transfer)}
          onApprove={() => {
            if (window.confirm(`Approve ${transfer.transferNumber}? FEFO batches will be selected and stock will leave ${transfer.sourceFacilityName}.`)) approveMutation.mutate(transfer.id);
          }}
          onReceive={() => receiveMutation.mutate({ id: transfer.id, drafts: receiptDraftFor(transfer) })}
          onReceiptChange={(allocationId, update) => updateReceipt(transfer, allocationId, update)}
          approveBusy={approveMutation.isPending && approveMutation.variables === transfer.id}
          receiveBusy={receiveMutation.isPending && receiveMutation.variables?.id === transfer.id} />)}</div>}
    </div>
  );
}

function TransferCard({ transfer, facilityId, receiptDraft, onApprove, onReceive, onReceiptChange, approveBusy, receiveBusy }: {
  transfer: StockTransfer; facilityId: string; receiptDraft: Record<string, ReceiveDraft>; onApprove: () => void; onReceive: () => void;
  onReceiptChange: (allocationId: string, update: Partial<ReceiveDraft>) => void; approveBusy: boolean; receiveBusy: boolean;
}) {
  const canApprove = transfer.status === "PENDING_APPROVAL" && transfer.sourceFacilityId === facilityId;
  const canReceive = transfer.status === "IN_TRANSIT" && transfer.destinationFacilityId === facilityId;
  return (
    <Card className="p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div><p className="m-0 font-mono text-[15px] font-semibold text-text-primary">{transfer.transferNumber}</p>
          <p className="mb-0 mt-1 text-[13px] text-text-secondary">{transfer.sourceFacilityName} → {transfer.destinationFacilityName} · {formatDateTime(transfer.initiatedAt)}</p>
          <p className="mb-0 mt-1 text-[13px] text-text-secondary">Reason: {transfer.reason}</p></div>
        <span className="rounded-full bg-surface-sunken px-3 py-1 text-[12px] font-semibold text-text-primary">{STATUS_LABEL[transfer.status]}</span>
      </div>
      <div className="mt-4 flex flex-col gap-3">
        {transfer.lines.map((line) => <div key={line.lineId} className="rounded-xl border border-border-subtle p-3">
          <p className="m-0 text-[13.5px] font-semibold text-text-primary">{line.productName} <span className="font-normal text-text-secondary">({line.productCode}) · requested {line.requestedQuantity} {line.baseUnit.toLowerCase()}</span></p>
          {line.allocations.length > 0 && <div className="mt-2 overflow-x-auto"><table className="w-full min-w-[40rem] text-left text-[12.5px]"><thead><tr className="border-b border-border-subtle text-[10.5px] uppercase text-text-secondary"><th className="py-2 pr-3">Batch</th><th className="py-2 pr-3">Expiry</th><th className="py-2 pr-3">Dispatched</th>{transfer.status === "RECEIVED" && <><th className="py-2 pr-3">Received</th><th className="py-2 pr-3">Short</th><th className="py-2 pr-3">Damaged</th></>}</tr></thead>
            <tbody className="divide-y divide-border-subtle">{line.allocations.map((allocation) => <tr key={allocation.allocationId}><td className="py-2 pr-3 font-mono">{allocation.lotNumber}</td><td className="py-2 pr-3">{allocation.expiryDate ?? "No expiry"}</td><td className="py-2 pr-3">{allocation.dispatchedQuantity}</td>{transfer.status === "RECEIVED" && <><td className="py-2 pr-3">{allocation.receivedQuantity}</td><td className="py-2 pr-3">{allocation.shortageQuantity}</td><td className="py-2 pr-3">{allocation.damagedQuantity}</td></>}</tr>)}</tbody>
          </table></div>}
          {canReceive && line.allocations.length > 0 && <div className="mt-3 flex flex-col gap-3 border-t border-border-subtle pt-3">
            {line.allocations.map((allocation) => { const draft = receiptDraft[allocation.allocationId]; const variance = Number(draft?.received) < allocation.dispatchedQuantity || Number(draft?.damaged) > 0; return <div key={allocation.allocationId} className="grid grid-cols-1 gap-2 sm:grid-cols-4 sm:items-end">
              <p className="m-0 text-[12px] text-text-secondary">Batch {allocation.lotNumber}: {allocation.dispatchedQuantity} dispatched</p>
              <Input label="Arrived" type="number" min={0} max={allocation.dispatchedQuantity} step={1} value={draft?.received ?? String(allocation.dispatchedQuantity)} onChange={(event) => onReceiptChange(allocation.allocationId, { received: event.target.value })} />
              <Input label="Damaged" type="number" min={0} max={draft?.received ?? allocation.dispatchedQuantity} step={1} value={draft?.damaged ?? "0"} onChange={(event) => onReceiptChange(allocation.allocationId, { damaged: event.target.value })} />
              <Input label={variance ? "Shortage / damage explanation *" : "Variance note (optional)"} maxLength={500} value={draft?.note ?? ""} onChange={(event) => onReceiptChange(allocation.allocationId, { note: event.target.value })} placeholder="Explain any difference" />
            </div>; })}
          </div>}
        </div>)}
      </div>
      <div className="mt-4 flex flex-wrap items-center justify-between gap-3">
        <p className="m-0 text-[12px] text-text-secondary">{transfer.initiatedByName}{transfer.approvedByName ? ` · authorised by ${transfer.approvedByName}` : ""}{transfer.receivedByName ? ` · received by ${transfer.receivedByName}` : ""}</p>
        {canApprove && <Button variant="primary" loading={approveBusy} disabled={approveBusy} onClick={onApprove} icon={<Check className="size-4" aria-hidden />}>Approve and dispatch FEFO</Button>}
        {canReceive && <Button variant="primary" loading={receiveBusy} disabled={receiveBusy} onClick={onReceive} icon={<PackageCheck className="size-4" aria-hidden />}>Confirm receipt</Button>}
      </div>
    </Card>
  );
}
