import type { QueryClient } from "@tanstack/react-query";
import type { CountStatus } from "@/shared/api/pharmacyCounts";

// Every pharmacy cache key lives here, under one `["pharmacy", <area>, ...]`
// shape. Keeping the prefixes in one file is what makes invalidation
// trustworthy: a stock movement can name whole areas stale without a screen
// having to remember which keys it happens to use.
const ROOT = "pharmacy" as const;

export const pharmacyKeys = {
  stock: {
    all: [ROOT, "stock"] as const,
    list: (facilityId: string) => [ROOT, "stock", "list", facilityId] as const,
    dashboard: (facilityId: string) => [ROOT, "stock", "dashboard", facilityId] as const,
    lots: (productId: string) => [ROOT, "stock", "lots", productId] as const,
    history: (productId: string, facilityId: string) => [ROOT, "stock", "history", productId, facilityId] as const,
  },
  overview: {
    all: [ROOT, "overview"] as const,
    detail: (facilityId: string) => [ROOT, "overview", facilityId] as const,
  },
  products: {
    all: [ROOT, "products"] as const,
    detail: (productId: string) => [ROOT, "products", "detail", productId] as const,
    search: (scope: string, text: string) => [ROOT, "products", "search", scope, text] as const,
  },
  ledger: {
    all: [ROOT, "ledger"] as const,
    list: (filters: unknown, paging: { page: number; size: number }) => [ROOT, "ledger", "list", filters, paging] as const,
    balance: (facilityId: string, productId: string) => [ROOT, "ledger", "balance", facilityId, productId] as const,
  },
  receipts: {
    all: [ROOT, "receipts"] as const,
    list: (filters: unknown) => [ROOT, "receipts", "list", filters] as const,
    detail: (receiptId: string) => [ROOT, "receipts", "detail", receiptId] as const,
  },
  catalogue: {
    all: [ROOT, "catalogue"] as const,
    lookups: [ROOT, "catalogue", "lookups"] as const,
    list: (facilityId: string, filters: unknown) => [ROOT, "catalogue", "list", facilityId, filters] as const,
    detail: (productId: string, facilityId: string) => [ROOT, "catalogue", "detail", productId, facilityId] as const,
  },
  costCentres: {
    all: [ROOT, "cost-centres"] as const,
    list: (facilityId: string) => [ROOT, "cost-centres", "list", facilityId] as const,
    requirements: [ROOT, "cost-centres", "requirements"] as const,
    usage: (facilityId: string) => [ROOT, "cost-centres", "usage", facilityId] as const,
  },
  requisitions: {
    all: [ROOT, "requisitions"] as const,
    list: (filters: object) => [ROOT, "requisitions", "list", filters] as const,
    detail: (id: string) => [ROOT, "requisitions", "detail", id] as const,
    form: (demanderId: string) => [ROOT, "requisitions", "form", demanderId] as const,
    products: (demanderId: string, q: string) => [ROOT, "requisitions", "products", demanderId, q] as const,
    plan: (id: string) => [ROOT, "requisitions", "plan", id] as const,
  },
  purchaseOrders: {
    all: [ROOT, "purchase-orders"] as const,
    list: (filters: object) => [ROOT, "purchase-orders", "list", filters] as const,
    detail: (id: string) => [ROOT, "purchase-orders", "detail", id] as const,
    form: (facilityId: string) => [ROOT, "purchase-orders", "form", facilityId] as const,
    products: (filters: object) => [ROOT, "purchase-orders", "products", filters] as const,
    receiveForm: (id: string) => [ROOT, "purchase-orders", "receive-form", id] as const,
  },
  grns: {
    all: [ROOT, "grns"] as const,
    list: (filters: object) => [ROOT, "grns", "list", filters] as const,
    detail: (id: string) => [ROOT, "grns", "detail", id] as const,
  },
  demanders: {
    all: [ROOT, "demanders"] as const,
    list: (filters: object) => [ROOT, "demanders", "list", filters] as const,
    detail: (id: string) => [ROOT, "demanders", "detail", id] as const,
    options: (facilityId: string) => [ROOT, "demanders", "options", facilityId] as const,
    items: (id: string) => [ROOT, "demanders", "items", id] as const,
  },
  suppliers: {
    all: [ROOT, "suppliers"] as const,
    list: (status: string) => [ROOT, "suppliers", "list", status] as const,
    options: [ROOT, "suppliers", "options"] as const,
    receipts: (supplierId: string) => [ROOT, "suppliers", "receipts", supplierId] as const,
    detail: (supplierId: string) => [ROOT, "suppliers", "detail", supplierId] as const,
    contacts: (supplierId: string) => [ROOT, "suppliers", "contacts", supplierId] as const,
    products: (supplierId: string) => [ROOT, "suppliers", "products", supplierId] as const,
    purchaseOrders: (supplierId: string, from: string, to: string) =>
      [ROOT, "suppliers", "purchase-orders", supplierId, from, to] as const,
    filtered: (filters: object) => [ROOT, "suppliers", "filtered", filters] as const,
  },
  reorder: {
    all: [ROOT, "reorder"] as const,
    suppliers: (facilityId: string) => [ROOT, "reorder", "suppliers", facilityId] as const,
    sheet: (facilityId: string, supplierId: string) => [ROOT, "reorder", "sheet", facilityId, supplierId] as const,
  },
  counts: {
    all: [ROOT, "counts"] as const,
    setup: (facilityId: string) => [ROOT, "counts", "setup", facilityId] as const,
    list: (facilityId: string, status: CountStatus) => [ROOT, "counts", "list", facilityId, status] as const,
    detail: (countId: string, revealSystem: boolean) => [ROOT, "counts", "detail", countId, revealSystem] as const,
    detailOf: (countId: string) => [ROOT, "counts", "detail", countId] as const,
  },
  register: {
    all: [ROOT, "register"] as const,
    products: (facilityId: string) => [ROOT, "register", "products", facilityId] as const,
    book: (facilityId: string, productId: string) => [ROOT, "register", "book", facilityId, productId] as const,
    dayClose: (facilityId: string, productId: string, date: string) =>
      [ROOT, "register", "day-close", facilityId, productId, date] as const,
    witnesses: (facilityId: string) => [ROOT, "register", "witnesses", facilityId] as const,
  },
  dispensing: {
    all: [ROOT, "dispensing"] as const,
    queue: (facilityId: string) => [ROOT, "dispensing", "queue", facilityId] as const,
    prescription: (prescriptionId: string) => [ROOT, "dispensing", "prescription", prescriptionId] as const,
    search: (facilityId: string, query: string) => [ROOT, "dispensing", "search", facilityId, query] as const,
    arrivals: (facilityId: string) => [ROOT, "dispensing", "arrivals", facilityId] as const,
    collection: (prescriptionId: string) => [ROOT, "dispensing", "collection", prescriptionId] as const,
  },
  imports: {
    all: [ROOT, "imports"] as const,
    recent: (facilityId: string) => [ROOT, "imports", "recent", facilityId] as const,
    check: (supplierId: string | null, invoiceNumber: string, rows: unknown) =>
      [ROOT, "imports", "check", supplierId, invoiceNumber, rows] as const,
  },
  opening: {
    validate: (facilityId: string, rows: unknown) => [ROOT, "opening-stock", "validate", facilityId, rows] as const,
  },
};

// Everything a quantity change on the shelf can make stale: the stock list and
// its dashboard counts, the ledger and receipts that record it, the reorder
// suggestions and open counts computed from it, the scheduled-medicines
// register balances, what the dispensing queue says is in stock, and the
// Overview tab's cover, expiry and dispensing figures. Receiving,
// adjusting, reversing, counting and dispensing all go through here, so none of
// them can forget one.
export function invalidateAfterStockMovement(queryClient: QueryClient): Promise<unknown> {
  return Promise.all(
    [
      pharmacyKeys.stock.all,
      pharmacyKeys.ledger.all,
      pharmacyKeys.receipts.all,
      pharmacyKeys.reorder.all,
      pharmacyKeys.counts.all,
      pharmacyKeys.register.all,
      pharmacyKeys.dispensing.all,
      pharmacyKeys.overview.all,
    ].map((queryKey) => queryClient.invalidateQueries({ queryKey })),
  );
}
