// What an audit entry is about, in words, for the organization's audit
// trail and the platform's view of it.

interface AuditRecord {
  entityType: string;
  beforeValue: string | null;
  afterValue: string | null;
}

const ENTITY_NAMES: Record<string, string> = { CatalogueLookup: "Catalogue list item" };

/** "PharmacyProduct" -> "Pharmacy product". */
export function entityLabel(entityType: string): string {
  if (ENTITY_NAMES[entityType]) return ENTITY_NAMES[entityType];
  const text = entityType.replace(/([a-z0-9])([A-Z])/g, "$1 $2").replaceAll("_", " ").toLowerCase();
  return text.charAt(0).toUpperCase() + text.slice(1);
}

function parse(json: string | null): Record<string, unknown> {
  if (!json) return {};
  try {
    const value: unknown = JSON.parse(json);
    return value && typeof value === "object" && !Array.isArray(value) ? (value as Record<string, unknown>) : {};
  } catch {
    return {};
  }
}

/**
 * The record's name, e.g. "ARV1020 · Abacavir 20mg/1mL Solution" or
 * "Bin locations: Shelf A". Only for records that hold no personal
 * information (pharmacy products and catalogue list items); null otherwise.
 */
export function recordName(entry: AuditRecord): string | null {
  const after = parse(entry.afterValue);
  const before = parse(entry.beforeValue);
  const pick = (key: string) => {
    const value = after[key] ?? before[key];
    return typeof value === "string" && value.trim() !== "" ? value : null;
  };
  if (entry.entityType === "PharmacyProduct") {
    return [pick("code"), pick("name")].filter(Boolean).join(" · ") || null;
  }
  if (entry.entityType === "CatalogueLookup") {
    const label = pick("label");
    const list = pick("list");
    return label && list ? `${list}: ${label}` : label;
  }
  return null;
}

/** A save that recorded the same values before and after: nothing changed. */
export const nothingChanged = (entry: AuditRecord) =>
  entry.beforeValue !== null && entry.beforeValue === entry.afterValue;
