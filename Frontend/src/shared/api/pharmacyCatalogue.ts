import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import { queryString } from "./queryString";
import type { StockBaseUnit } from "./pharmacyStock";
import type { PagedResult } from "./types";

// Pharmacy -> Product Catalogue, backed by co.ehealth.platform.pharmacy.catalogue:
// the product list as one clinic sees it, the product editor, the dropdown
// lists ("sub-lists") and the master product list import.

const BASE = "/api/v1/pharmacy/catalogue";

/** The dropdown lists; the server's CatalogueList enum. */
export type CatalogueListCode =
  | "GENERIC_NAME"
  | "STRENGTH"
  | "TRADE_NAME"
  | "DOSAGE_FORM"
  | "PACK_TYPE"
  | "ROUTE"
  | "ADMINISTRATION_UNIT"
  | "DIRECTION"
  | "BIN_LOCATION"
  | "CONTRACT"
  | "GROUP_1"
  | "GROUP_2"
  | "CATEGORY"
  | "EXTENDED_PROPERTY"
  | "RESTRICTION"
  | "FORMULARY_LEVEL"
  | "EML_STATUS"
  | "STORAGE_TEMPERATURE"
  | "BIN_CATEGORY";

export interface CatalogueLookup {
  id: string;
  code: string | null;
  label: string;
  description: string | null;
  active: boolean;
  /** The list's extra columns (Tshwane's sub-list fields), by key. */
  attributes: Record<string, string>;
}

/** An extra column of a list, e.g. a bin location's category or a form's "Injectable". */
export interface LookupAttributeField {
  key: string;
  label: string;
  type: "TEXT" | "NUMBER" | "YES_NO" | "LIST";
  /** For LIST: the list its choices come from. */
  list: CatalogueListCode | null;
}

export interface CatalogueLookupList {
  code: CatalogueListCode;
  title: string;
  attributeFields: LookupAttributeField[];
  items: CatalogueLookup[];
}

export interface CatalogueLookups {
  lists: CatalogueLookupList[];
  /** ATC codes already used by a product, for suggestions. */
  atcCodes: string[];
}

export type ProductType = "DRUG" | "MEDICAL_SUPPLY" | "OTHER";
export type OrderType = "DEPOT" | "DDV" | "BUY_OUT" | "INTERNAL";
export type VenClass = "V" | "E" | "N";
export type AbcClass = "A" | "B" | "C";
export type ReorderStatus = "AUTOMATIC" | "MANUAL" | "BUDGET";

/** Catalogue details of a product; ids point at lookup items. Same shape in and out. */
export interface CatalogueFields {
  ecn: string | null;
  nsn: string | null;
  financialCode: string | null;
  genericNameId: string | null;
  strengthId: string | null;
  tradeNameId: string | null;
  dosageFormId: string | null;
  extendedPropertyIds: string[];
  excludeGenericInDescription: boolean;
  packSize: number | null;
  packTypeId: string | null;
  moq: number | null;
  packCost: number | null;
  markupPercent: number | null;
  contractId: string | null;
  vatExempt: boolean;
  breakPack: boolean;
  routeId: string | null;
  directionId: string | null;
  administrationUnitId: string | null;
  schedule: number | null;
  storageTemperatureId: string | null;
  storageConditions: string | null;
  injectable: boolean;
  paediatric: boolean;
  pregnancy: boolean;
  productType: ProductType;
  orderType: OrderType | null;
  atcCode: string | null;
  group1Id: string | null;
  group2Id: string | null;
  categoryId: string | null;
  restrictionId: string | null;
  formularyLevelId: string | null;
  emlStatusId: string | null;
  ven: VenClass | null;
  abc: AbcClass | null;
  institution: boolean;
  institutionFormulary: boolean;
  reorderStatus: ReorderStatus | null;
  noReorderAlerts: boolean;
}

/** How one clinic keeps a product. */
export interface StockProfileFields {
  stocked: boolean;
  binLocationId: string | null;
  minimum: number | null;
  maximum: number | null;
  safetyStock: number | null;
  leadTimeDays: number | null;
  reviewPeriodDays: number | null;
  reorderPoint: number | null;
  safetyFactor: number | null;
  orderCycleDays: number | null;
  autoReturn: boolean;
  avgMonthlyConsumption: number | null;
  stdDeviation: number | null;
  serviceLevelZ: number | null;
}

export interface CatalogueProduct {
  id: string;
  icn: string;
  description: string;
  barcode: string | null;
  stockUnit: StockBaseUnit;
  active: boolean;
  catalogue: CatalogueFields;
  /** Null when no clinic was named in the request. */
  stockProfile: StockProfileFields | null;
  autoCode: string | null;
  suggestedDescription: string | null;
  dispensingReady: boolean;
  dispensingMissing: string[];
  /** On hand at the clinic, in the stock unit; null when no clinic was named. */
  onHand: number | null;
  /** Moves on every save; sent back so a stale save is refused. */
  version: number;
  createdByName: string;
  createdAt: string;
  updatedByName: string | null;
  updatedAt: string | null;
}

export interface CatalogueProductPayload {
  icn: string;
  description: string;
  barcode: string | null;
  stockUnit: StockBaseUnit;
  active: boolean;
  catalogue: CatalogueFields;
  facilityId: string;
  stockProfile: StockProfileFields;
  /** The version the editor opened; left out when adding. */
  version?: number;
}

export interface CatalogueRow {
  id: string;
  icn: string;
  description: string;
  active: boolean;
  atcCode: string | null;
  nsn: string | null;
  ecn: string | null;
  orderType: OrderType | null;
  ven: VenClass | null;
  category: string | null;
  group1: string | null;
  group2: string | null;
  contract: string | null;
  moq: number | null;
  packCost: number | null;
  schedule: number | null;
  binLocation: string | null;
  minimum: number | null;
  maximum: number | null;
  safetyStock: number | null;
  stocked: boolean;
  dispensingReady: boolean;
  /** On hand at the clinic, in the stock unit. */
  onHand: number;
  /** Earliest expiry of the stock on hand (YYYY-MM-DD). */
  nextExpiry: string | null;
}

export interface CatalogueSummary {
  total: number;
  active: number;
  stockedHere: number;
  incomplete: number;
  /** Stocked here with less on hand than the minimum. */
  belowMinimum: number;
  /** Stocked here with something on hand. */
  inStock: number;
  /** With stock expiring within 30 days. */
  expiringSoon: number;
  /** Value of the stock on hand at pack cost. */
  stockValue: number;
}

export type StockLevelFilter = "BELOW_MIN" | "ABOVE_MAX" | "IN_STOCK" | "OUT_OF_STOCK" | "EXPIRING";

export interface CataloguePage extends PagedResult<CatalogueRow> {
  summary: CatalogueSummary;
}

export interface CatalogueFilters {
  q?: string;
  active?: boolean;
  categoryId?: string;
  group1Id?: string;
  group2Id?: string;
  contractId?: string;
  binLocationId?: string;
  orderType?: OrderType;
  ven?: VenClass;
  stocked?: boolean;
  dispensingReady?: boolean;
  stock?: StockLevelFilter;
}

/** What switching a product on for a clinic may fill in on the way (Tshwane asks for these first). */
export interface StockingDetails {
  minimum: number | null;
  maximum: number | null;
  binLocationId: string | null;
  group1Id: string | null;
}

/** One entry of a product's change log, from the audit trail. */
export interface ProductChange {
  id: string;
  action: string;
  at: string;
  byName: string | null;
  /** The clinic the change was made for, if it was made for one. */
  facilityName: string | null;
  before: Record<string, unknown> | null;
  after: Record<string, unknown> | null;
}

export interface MasterListImportResult {
  created: number;
  updated: number;
  skipped: number;
  listItemsAdded: number;
  problems: Array<{ rowNumber: number; icn: string | null; message: string }>;
}

const auth = () => ({ headers: tenantAuthHeaders() });

export function getCatalogueLookups(): Promise<CatalogueLookups> {
  return apiClient.get<CatalogueLookups>(`${BASE}/lookups`, auth());
}

export function addCatalogueLookup(
  list: CatalogueListCode,
  payload: { label: string; code?: string | null; description?: string | null; attributes?: Record<string, string> },
): Promise<CatalogueLookup> {
  return apiClient.post<CatalogueLookup>(`${BASE}/lookups/${list}`, payload, auth());
}

export function updateCatalogueLookup(
  id: string,
  payload: { label: string; code: string | null; description: string | null; active: boolean; attributes: Record<string, string> },
): Promise<CatalogueLookup> {
  return apiClient.patch<CatalogueLookup>(`${BASE}/lookups/items/${id}`, payload, auth());
}

export function getCatalogueProducts(
  facilityId: string,
  filters: CatalogueFilters,
  page: number,
  size: number,
): Promise<CataloguePage> {
  return apiClient.get<CataloguePage>(`${BASE}/products?${queryString({ facilityId, ...filters, page, size })}`, auth());
}

export function getCatalogueProduct(id: string, facilityId: string): Promise<CatalogueProduct> {
  return apiClient.get<CatalogueProduct>(`${BASE}/products/${id}?${queryString({ facilityId })}`, auth());
}

export function createCatalogueProduct(payload: CatalogueProductPayload): Promise<CatalogueProduct> {
  return apiClient.post<CatalogueProduct>(`${BASE}/products`, payload, auth());
}

export function updateCatalogueProduct(id: string, payload: CatalogueProductPayload): Promise<CatalogueProduct> {
  return apiClient.put<CatalogueProduct>(`${BASE}/products/${id}`, payload, auth());
}

export function setProductStocked(id: string, facilityId: string, stocked: boolean, details?: StockingDetails): Promise<CatalogueProduct> {
  return apiClient.put<CatalogueProduct>(`${BASE}/products/${id}/stocking`, { facilityId, stocked, ...details }, auth());
}

export function getProductChanges(id: string): Promise<ProductChange[]> {
  return apiClient.get<ProductChange[]>(`${BASE}/products/${id}/changes`, auth());
}

export function checkIcnTaken(icn: string, exceptId?: string): Promise<{ taken: boolean }> {
  return apiClient.get<{ taken: boolean }>(`${BASE}/products/code-check?${queryString({ icn, exceptId })}`, auth());
}

/**
 * Rows are header -> cell maps exactly as the sheet names its columns; the
 * server matches the names. rowNumbers are the rows' numbers in the file, so
 * problems point at the right line.
 */
export function importMasterList(facilityId: string, rows: Array<Record<string, string>>, rowNumbers: number[]): Promise<MasterListImportResult> {
  return apiClient.post<MasterListImportResult>(`${BASE}/import`, { facilityId, rows, rowNumbers }, auth());
}
