import type { StockBaseUnit } from "@/shared/api/pharmacyStock";
import type {
  AbcClass,
  CatalogueFields,
  CatalogueProduct,
  CatalogueProductPayload,
  OrderType,
  ProductType,
  ReorderStatus,
  StockProfileFields,
  VenClass,
} from "@/shared/api/pharmacyCatalogue";

// The product editor's form and the catalogue's working rules (suggested
// description, automatic code, selling price, level calculator), free of
// React so they can be reasoned about on their own. The server stands by the
// same rules in ProductDescription.java.

/** Every input as the user types it: text stays text until Save. */
export interface ProductForm {
  icn: string;
  description: string;
  /** While true the description follows the suggestion; typing in it turns this off. */
  descriptionAuto: boolean;
  barcode: string;
  stockUnit: StockBaseUnit;
  active: boolean;
  ecn: string;
  nsn: string;
  financialCode: string;
  genericNameId: string;
  strengthId: string;
  tradeNameId: string;
  dosageFormId: string;
  extendedPropertyIds: string[];
  excludeGenericInDescription: boolean;
  packSize: string;
  packTypeId: string;
  moq: string;
  packCost: string;
  markupPercent: string;
  contractId: string;
  vatExempt: boolean;
  breakPack: boolean;
  routeId: string;
  directionId: string;
  administrationUnitId: string;
  schedule: string;
  storageTemperatureId: string;
  storageConditions: string;
  injectable: boolean;
  paediatric: boolean;
  pregnancy: boolean;
  productType: ProductType;
  orderType: OrderType | "";
  atcCode: string;
  group1Id: string;
  group2Id: string;
  categoryId: string;
  restrictionId: string;
  formularyLevelId: string;
  emlStatusId: string;
  ven: VenClass | "";
  abc: AbcClass | "";
  institution: boolean;
  institutionFormulary: boolean;
  reorderStatus: ReorderStatus | "";
  noReorderAlerts: boolean;
  stocked: boolean;
  binLocationId: string;
  minimum: string;
  maximum: string;
  safetyStock: string;
  leadTimeDays: string;
  reviewPeriodDays: string;
  reorderPoint: string;
  safetyFactor: string;
  orderCycleDays: string;
  autoReturn: boolean;
  avgMonthlyConsumption: string;
  stdDeviation: string;
  serviceLevelZ: string;
}

export type FormErrors = Partial<Record<keyof ProductForm, string>>;
export type SetField = <K extends keyof ProductForm>(key: K, value: ProductForm[K]) => void;

export const EDITOR_TABS = [
  { id: "code", label: "Code & Description" },
  { id: "pack", label: "Pack & Pricing" },
  { id: "dispensing", label: "Dispensing" },
  { id: "classification", label: "Classification" },
  { id: "stock", label: "Status & Stock" },
] as const;
export type EditorTabId = (typeof EDITOR_TABS)[number]["id"];

/** Which tab a field sits on, so a failed Save can open the tab with the first problem. */
const TAB_OF: Partial<Record<keyof ProductForm, EditorTabId>> = {
  packSize: "pack", moq: "pack", packCost: "pack", markupPercent: "pack",
  routeId: "dispensing", schedule: "dispensing", storageConditions: "dispensing",
  atcCode: "classification", orderType: "classification", group1Id: "classification",
  binLocationId: "stock", minimum: "stock", maximum: "stock", safetyStock: "stock", leadTimeDays: "stock", reviewPeriodDays: "stock",
  reorderPoint: "stock", safetyFactor: "stock", orderCycleDays: "stock", avgMonthlyConsumption: "stock",
  stdDeviation: "stock", serviceLevelZ: "stock",
};
export const tabOfField = (field: keyof ProductForm): EditorTabId => TAB_OF[field] ?? "code";

export const PRODUCT_TYPES: Array<{ value: ProductType; label: string }> = [
  { value: "DRUG", label: "Drug" },
  { value: "MEDICAL_SUPPLY", label: "Med Sup." },
  { value: "OTHER", label: "Other" },
];
export const ORDER_TYPES: Array<{ value: OrderType; label: string }> = [
  { value: "DEPOT", label: "Depot" },
  { value: "DDV", label: "DDV" },
  { value: "BUY_OUT", label: "Buy Out" },
  { value: "INTERNAL", label: "Internal" },
];
export const VEN_CLASSES: Array<{ value: VenClass; label: string }> = [
  { value: "V", label: "V - Vital" },
  { value: "E", label: "E - Essential" },
  { value: "N", label: "N - Non-essential" },
];
export const ABC_CLASSES: Array<{ value: AbcClass; label: string }> = [
  { value: "A", label: "A - High cost" },
  { value: "B", label: "B - Medium" },
  { value: "C", label: "C - Low cost" },
];
export const REORDER_STATUSES: Array<{ value: ReorderStatus; label: string }> = [
  { value: "AUTOMATIC", label: "Automatic" },
  { value: "MANUAL", label: "Manual" },
  { value: "BUDGET", label: "Budget" },
];
export const STOCK_UNITS: Array<{ value: StockBaseUnit; label: string }> = [
  { value: "SEALED_PACK", label: "Pack" },
  { value: "BOTTLE", label: "Bottle" },
  { value: "VIAL", label: "Vial" },
  { value: "BOX", label: "Box" },
  { value: "KIT", label: "Kit" },
  { value: "EACH", label: "Each (single item)" },
  { value: "TABLET", label: "Tablet" },
  { value: "CAPSULE", label: "Capsule" },
];
/** Service levels of the level calculator, as z-scores. */
export const SERVICE_LEVELS = [
  { value: "1.28", label: "90% (z = 1.28)" },
  { value: "1.65", label: "95% (z = 1.65)" },
  { value: "1.96", label: "97.5% (z = 1.96)" },
  { value: "2.33", label: "99% (z = 2.33)" },
];
export const orderTypeLabel = (value: OrderType | null) => ORDER_TYPES.find((o) => o.value === value)?.label ?? "";

export function blankForm(): ProductForm {
  return {
    icn: "", description: "", descriptionAuto: true, barcode: "", stockUnit: "SEALED_PACK", active: true,
    ecn: "", nsn: "", financialCode: "", genericNameId: "", strengthId: "", tradeNameId: "", dosageFormId: "",
    extendedPropertyIds: [], excludeGenericInDescription: false,
    packSize: "", packTypeId: "", moq: "", packCost: "", markupPercent: "", contractId: "", vatExempt: false,
    breakPack: false,
    routeId: "", directionId: "", administrationUnitId: "", schedule: "", storageTemperatureId: "",
    storageConditions: "", injectable: false, paediatric: false, pregnancy: false,
    productType: "DRUG", orderType: "", atcCode: "", group1Id: "", group2Id: "", categoryId: "", restrictionId: "",
    formularyLevelId: "", emlStatusId: "", ven: "", abc: "", institution: false, institutionFormulary: false,
    reorderStatus: "", noReorderAlerts: false,
    stocked: true, binLocationId: "", minimum: "", maximum: "", safetyStock: "", leadTimeDays: "",
    reviewPeriodDays: "", reorderPoint: "", safetyFactor: "", orderCycleDays: "", autoReturn: false,
    avgMonthlyConsumption: "", stdDeviation: "", serviceLevelZ: "",
  };
}

const text = (value: string | number | null | undefined) => (value === null || value === undefined ? "" : String(value));

export function formFromProduct(product: CatalogueProduct): ProductForm {
  const c = product.catalogue;
  const p = product.stockProfile;
  return {
    icn: product.icn,
    description: product.description,
    // A description that already matches the suggestion keeps following it.
    descriptionAuto: product.description === (product.suggestedDescription ?? ""),
    barcode: text(product.barcode),
    stockUnit: product.stockUnit,
    active: product.active,
    ecn: text(c.ecn), nsn: text(c.nsn), financialCode: text(c.financialCode),
    genericNameId: text(c.genericNameId), strengthId: text(c.strengthId), tradeNameId: text(c.tradeNameId),
    dosageFormId: text(c.dosageFormId), extendedPropertyIds: [...c.extendedPropertyIds],
    excludeGenericInDescription: c.excludeGenericInDescription,
    packSize: text(c.packSize), packTypeId: text(c.packTypeId), moq: text(c.moq), packCost: text(c.packCost),
    markupPercent: text(c.markupPercent), contractId: text(c.contractId), vatExempt: c.vatExempt,
    breakPack: c.breakPack,
    routeId: text(c.routeId), directionId: text(c.directionId), administrationUnitId: text(c.administrationUnitId),
    schedule: text(c.schedule), storageTemperatureId: text(c.storageTemperatureId),
    storageConditions: text(c.storageConditions), injectable: c.injectable, paediatric: c.paediatric,
    pregnancy: c.pregnancy,
    productType: c.productType, orderType: c.orderType ?? "", atcCode: text(c.atcCode), group1Id: text(c.group1Id),
    group2Id: text(c.group2Id), categoryId: text(c.categoryId), restrictionId: text(c.restrictionId),
    formularyLevelId: text(c.formularyLevelId), emlStatusId: text(c.emlStatusId), ven: c.ven ?? "", abc: c.abc ?? "",
    institution: c.institution, institutionFormulary: c.institutionFormulary,
    reorderStatus: c.reorderStatus ?? "", noReorderAlerts: c.noReorderAlerts,
    stocked: p?.stocked ?? false, binLocationId: text(p?.binLocationId), minimum: text(p?.minimum),
    maximum: text(p?.maximum), safetyStock: text(p?.safetyStock), leadTimeDays: text(p?.leadTimeDays),
    reviewPeriodDays: text(p?.reviewPeriodDays), reorderPoint: text(p?.reorderPoint),
    safetyFactor: text(p?.safetyFactor), orderCycleDays: text(p?.orderCycleDays), autoReturn: p?.autoReturn ?? false,
    avgMonthlyConsumption: text(p?.avgMonthlyConsumption), stdDeviation: text(p?.stdDeviation),
    serviceLevelZ: text(p?.serviceLevelZ),
  };
}

const num = (value: string): number | null => (value.trim() === "" ? null : Number(value));
const id = (value: string): string | null => value || null;
const str = (value: string): string | null => value.trim() || null;

export function toPayload(form: ProductForm, facilityId: string, version?: number): CatalogueProductPayload {
  const catalogue: CatalogueFields = {
    ecn: str(form.ecn), nsn: str(form.nsn), financialCode: str(form.financialCode),
    genericNameId: id(form.genericNameId), strengthId: id(form.strengthId), tradeNameId: id(form.tradeNameId),
    dosageFormId: id(form.dosageFormId), extendedPropertyIds: form.extendedPropertyIds,
    excludeGenericInDescription: form.excludeGenericInDescription,
    packSize: num(form.packSize), packTypeId: id(form.packTypeId), moq: num(form.moq), packCost: num(form.packCost),
    markupPercent: num(form.markupPercent), contractId: id(form.contractId), vatExempt: form.vatExempt,
    breakPack: form.breakPack,
    routeId: id(form.routeId), directionId: id(form.directionId), administrationUnitId: id(form.administrationUnitId),
    schedule: num(form.schedule), storageTemperatureId: id(form.storageTemperatureId),
    storageConditions: str(form.storageConditions), injectable: form.injectable, paediatric: form.paediatric,
    pregnancy: form.pregnancy,
    productType: form.productType, orderType: form.orderType || null, atcCode: str(form.atcCode),
    group1Id: id(form.group1Id), group2Id: id(form.group2Id), categoryId: id(form.categoryId),
    restrictionId: id(form.restrictionId), formularyLevelId: id(form.formularyLevelId),
    emlStatusId: id(form.emlStatusId), ven: form.ven || null, abc: form.abc || null, institution: form.institution,
    institutionFormulary: form.institutionFormulary, reorderStatus: form.reorderStatus || null,
    noReorderAlerts: form.noReorderAlerts,
  };
  const stockProfile: StockProfileFields = {
    stocked: form.stocked, binLocationId: id(form.binLocationId), minimum: num(form.minimum),
    maximum: num(form.maximum), safetyStock: num(form.safetyStock), leadTimeDays: num(form.leadTimeDays),
    reviewPeriodDays: num(form.reviewPeriodDays), reorderPoint: num(form.reorderPoint),
    safetyFactor: num(form.safetyFactor), orderCycleDays: num(form.orderCycleDays), autoReturn: form.autoReturn,
    avgMonthlyConsumption: num(form.avgMonthlyConsumption), stdDeviation: num(form.stdDeviation),
    serviceLevelZ: num(form.serviceLevelZ),
  };
  return {
    icn: form.icn.trim(), description: form.description.trim(), barcode: str(form.barcode),
    stockUnit: form.stockUnit, active: form.active, catalogue, facilityId, stockProfile, version,
  };
}
/** A pack size as the description and code show it: "56.0" -> "56". */
export const packText = (value: string) => (value.trim() !== "" && Number.isFinite(Number(value)) ? String(Number(value)) : value.trim());

/** Tshwane's "Add New Product" form insists on these; editing an existing product does not. */
export const REQUIRED_TO_ADD: Array<[keyof ProductForm, string]> = [
  ["ecn", "Enter the ECN."],
  ["nsn", "Enter the NSN."],
  ["genericNameId", "Choose the generic name."],
  ["strengthId", "Choose the strength."],
  ["dosageFormId", "Choose the form."],
  ["packSize", "Enter the pack size."],
  ["packCost", "Enter the pack cost."],
  ["routeId", "Choose the route (MOA)."],
  ["schedule", "Choose the schedule."],
  ["orderType", "Choose the order type."],
  ["atcCode", "Enter the ATC code."],
  ["group1Id", "Choose Group 1."],
  ["safetyStock", "Enter the safety stock."],
  ["minimum", "Enter the minimum."],
  ["maximum", "Enter the maximum."],
];

/** Tshwane will not switch a product on for a clinic until these are known. */
export const REQUIRED_TO_STOCK: Array<[keyof ProductForm, string]> = [
  ["minimum", "Enter the minimum before stocking it here."],
  ["maximum", "Enter the maximum before stocking it here."],
  ["binLocationId", "Choose a bin location before stocking it here."],
  ["group1Id", "Choose Group 1 before stocking it here."],
];

const MAX_INT = 2_147_483_647;
const WHOLE: Array<keyof ProductForm> = ["moq", "minimum", "maximum", "safetyStock", "leadTimeDays", "reviewPeriodDays", "orderCycleDays"];
/** Decimal fields and the most whole digits the server stores for each. */
const DECIMAL: Array<[keyof ProductForm, number]> = [
  ["packCost", 12], ["markupPercent", 5], ["reorderPoint", 10], ["safetyFactor", 4], ["avgMonthlyConsumption", 10], ["stdDeviation", 10],
];

/**
 * isNew applies Tshwane's add-form rules; switchingOn (the clinic did not
 * stock the product before this save) applies its rules for stocking it.
 */
export function validate(form: ProductForm, rules: { isNew: boolean; switchingOn: boolean }): FormErrors {
  const errors: FormErrors = {};
  const blank = (field: keyof ProductForm) => {
    const value = form[field];
    return Array.isArray(value) ? value.length === 0 : String(value).trim() === "";
  };
  if (rules.isNew) for (const [field, message] of REQUIRED_TO_ADD) if (blank(field)) errors[field] = message;
  if (rules.switchingOn && form.stocked) for (const [field, message] of REQUIRED_TO_STOCK) if (blank(field) && !errors[field]) errors[field] = message;

  if (!form.icn.trim()) errors.icn = "Enter the ICN.";
  else if (form.icn.trim().length > 50) errors.icn = "The ICN can be at most 50 characters.";
  if (!form.description.trim()) errors.description = "Enter a description, or fill in the fields above to build one.";
  else if (form.description.trim().length > 200) errors.description = "The description can be at most 200 characters.";
  for (const field of WHOLE) {
    const value = (form[field] as string).trim();
    if (value !== "" && (!/^\d+$/.test(value) || Number(value) > MAX_INT)) errors[field] = "Enter a whole number, 0 or more.";
  }
  for (const [field, digits] of DECIMAL) {
    const value = (form[field] as string).trim();
    if (value !== "" && !new RegExp(`^\\d{1,${digits}}(\\.\\d{1,2})?$`).test(value)) {
      errors[field] = `Enter a number, 0 or more, with at most ${digits} digits before the point and 2 after.`;
    }
  }
  const pack = form.packSize.trim();
  if (pack !== "" && !(/^\d{1,9}(\.\d{1,3})?$/.test(pack) && Number(pack) > 0)) errors.packSize = "Enter a pack size above 0, with at most 3 decimals.";
  if (form.schedule.trim() !== "" && !/^[0-8]$/.test(form.schedule.trim())) errors.schedule = "The schedule is a number from 0 to 8.";
  if (!errors.minimum && !errors.maximum && form.minimum.trim() !== "" && form.maximum.trim() !== ""
    && Number(form.minimum) > Number(form.maximum)) {
    errors.maximum = "The maximum cannot be less than the minimum.";
  }
  return errors;
}

/** "Abacavir 300mg Tablet; 56 Tablet [PO]"; empty when nothing is known yet. */
export function suggestDescription(parts: {
  generic?: string; strength?: string; form?: string; packSize?: string; packType?: string; route?: string;
  excludeGeneric: boolean;
}): string {
  const join = (separator: string, values: Array<string | undefined>) => values.map((v) => v?.trim()).filter(Boolean).join(separator);
  const item = join(" ", [parts.excludeGeneric ? undefined : parts.generic, parts.strength, parts.form]);
  const pack = join(" ", [parts.packSize ? packText(parts.packSize) : undefined, parts.packType]);
  const body = join("; ", [item, pack]);
  if (!body) return "";
  return parts.route?.trim() ? `${body} [${parts.route.trim()}]` : body;
}

/** F-GENE-STRN-PACK: form initial, four letters of the generic, four digits each of strength and pack. */
export function autoCode(generic: string | undefined, strength: string | undefined, form: string | undefined, packSize: string): string {
  if (!form?.trim()) return "";
  const digits = (value: string | undefined) => (value?.trim() ? value.replace(/[^0-9]/g, "").slice(0, 4).padStart(4, "0") : "----");
  const genericPart = generic?.trim() ? generic.trim().toUpperCase().slice(0, 4).padEnd(4, "-") : "----";
  return `${form.trim().charAt(0).toUpperCase()}-${genericPart}-${digits(strength)}-${digits(packText(packSize))}`;
}

/** What a product still needs before it can be dispensed (Tshwane's "Dispensing Ready"). */
export function missingForDispensing(form: ProductForm): string[] {
  const missing: string[] = [];
  if (!form.genericNameId) missing.push("Generic name");
  if (!form.strengthId) missing.push("Strength");
  if (!form.dosageFormId) missing.push("Form");
  if (!form.packSize.trim()) missing.push("Pack size");
  if (!form.routeId) missing.push("Route (MOA)");
  return missing;
}

/** Selling price = pack cost plus the markup percentage; null without a cost. */
export function sellingPrice(packCost: string, markupPercent: string): number | null {
  const cost = Number(packCost);
  if (!packCost.trim() || !Number.isFinite(cost) || cost <= 0) return null;
  const markup = Number(markupPercent);
  return cost + (cost * (Number.isFinite(markup) ? markup : 0)) / 100;
}

export interface CalculatedLevels {
  safety: number;
  minimum: number;
  maximum: number;
  /** What to order now to reach the calculated maximum (Tshwane's Order Qty). */
  orderQuantity: number;
  /** The working, in words, for the pharmacist to check. */
  formula: string;
}

/**
 * Tshwane's level calculator: safety = z x sigma x sqrt(lead / 30),
 * min = safety + monthly use x lead / 30, max = min + monthly use x review / 30,
 * order = max - on hand (not below 0). Null until any input is above 0, as there.
 */
export function calculateLevels(form: ProductForm, onHand: number): CalculatedLevels | null {
  const value = (input: string) => Math.max(Number(input) || 0, 0);
  const avg = value(form.avgMonthlyConsumption);
  const sigma = value(form.stdDeviation);
  const z = value(form.serviceLevelZ);
  const lead = value(form.leadTimeDays);
  const review = value(form.reviewPeriodDays);
  if (!(avg > 0 || sigma > 0 || z > 0 || lead > 0 || review > 0)) return null;
  const safety = z * sigma * Math.sqrt(lead / 30);
  const leadDemand = avg * (lead / 30);
  const reviewDemand = avg * (review / 30);
  const minimum = safety + leadDemand;
  const maximum = minimum + reviewDemand;
  const r = (n: number) => (Number.isFinite(n) ? Math.round(n) : 0);
  const d = (n: number) => n.toFixed(2);
  return {
    safety: r(safety),
    minimum: r(minimum),
    maximum: r(maximum),
    orderQuantity: Math.max(r(maximum) - onHand, 0),
    formula: `Safety = ${d(z)} x ${d(sigma)} x sqrt(${d(lead)}/30) = ${r(safety)} | Min = ${r(safety)} + ${r(leadDemand)} = ${r(minimum)} | Max = ${r(minimum)} + ${r(reviewDemand)} = ${r(maximum)}`,
  };
}

export const formatRand = (amount: number | null) =>
  amount === null ? "" : `R ${amount.toLocaleString("en-US", { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
