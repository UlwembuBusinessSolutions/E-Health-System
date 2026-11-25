import clsx from "clsx";
import { Calculator, CheckCircle2, CircleAlert, Wand2 } from "lucide-react";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import { LookupField } from "./LookupField";
import { CheckField, ChoiceField, Section } from "@/pharmacy/components/formFields";
import { TextField, type TabProps } from "./editorFields";
import {
  ABC_CLASSES,
  ORDER_TYPES,
  PRODUCT_TYPES,
  REORDER_STATUSES,
  SERVICE_LEVELS,
  STOCK_UNITS,
  VEN_CLASSES,
  calculateLevels,
  formatRand,
  sellingPrice,
} from "./catalogueRules";

// The five tabs of the product editor. Each is a plain view of the form:
// state, saving and the rules live in ProductEditorPage and catalogueRules.

export function CodeTab(props: TabProps & {
  isNew: boolean;
  description: string;
  suggestion: string;
  onDescription: (text: string) => void;
  onUseSuggestion: () => void;
  icnTaken: boolean;
  autoCode: string;
  missing: string[];
}) {
  const { form, set, errors, lookup, lookups, isNew, description, suggestion } = props;
  const extended = lookups.items("EXTENDED_PROPERTY").filter((i) => i.active || form.extendedPropertyIds.includes(i.id));
  const toggleExtended = (id: string) =>
    set("extendedPropertyIds", form.extendedPropertyIds.includes(id) ? form.extendedPropertyIds.filter((x) => x !== id) : [...form.extendedPropertyIds, id]);

  return (
    <div className="space-y-6">
      <Section title="Codes" description="The ICN is the product's own code and cannot change once saved.">
        <TextField
          field="icn" label="ICN" required form={form} set={set} maxLength={50} disabled={!isNew}
          errors={props.icnTaken ? { ...errors, icn: "Another product already has this ICN." } : errors}
        />
        <TextField field="ecn" label="ECN" form={form} set={set} errors={errors} maxLength={40} />
        <TextField field="nsn" label="NSN" form={form} set={set} errors={errors} maxLength={40} />
        <TextField field="financialCode" label="Financial code" form={form} set={set} errors={errors} maxLength={40} />
        <TextField field="barcode" label="Barcode (unit pack)" form={form} set={set} errors={errors} maxLength={64} inputMode="numeric" />
        <div className="flex flex-col gap-1.5">
          <span className="text-[13px] font-medium text-text-primary">Automatic code</span>
          <span className="flex h-11 items-center rounded-lg border border-dashed border-border-strong bg-surface-sunken px-3.5 font-mono text-[14px] text-text-primary">
            {props.autoCode || <span className="font-sans text-[13px] text-text-secondary">Choose a form first</span>}
          </span>
        </div>
      </Section>

      <Section title="Medicine" description="These build the description and decide whether the product can be dispensed.">
        <LookupField {...lookup("GENERIC_NAME", "genericNameId", "Generic name")} />
        <LookupField {...lookup("STRENGTH", "strengthId", "Strength")} />
        <LookupField {...lookup("DOSAGE_FORM", "dosageFormId", "Form")} />
        <LookupField {...lookup("TRADE_NAME", "tradeNameId", "Trade or other name")} />
      </Section>

      <section className="border-t border-border-subtle pt-5">
        <h3 className="text-[14px] font-semibold text-text-primary">Description</h3>
        <div className="mt-4 space-y-3">
          <Input
            label="Description"
            required
            value={description}
            maxLength={200}
            onChange={(e) => props.onDescription(e.target.value)}
            error={errors.description}
            hint={form.descriptionAuto ? "Built from the fields on these tabs as you fill them in." : "Typed by hand."}
          />
          <div className="flex flex-wrap items-center gap-3">
            {!form.descriptionAuto && suggestion && (
              <Button variant="secondary" icon={<Wand2 className="size-4" aria-hidden />} onClick={props.onUseSuggestion}>
                Use “{suggestion}”
              </Button>
            )}
            <label className="flex items-center gap-2 text-[13.5px] text-text-primary">
              <input type="checkbox" className="size-4 accent-brand-500" checked={form.excludeGenericInDescription} onChange={(e) => set("excludeGenericInDescription", e.target.checked)} />
              Leave the generic name out of the description
            </label>
          </div>
          <DispensingReadiness missing={props.missing} />
        </div>
      </section>

      <section className="border-t border-border-subtle pt-5">
        <h3 className="text-[14px] font-semibold text-text-primary">Extended properties</h3>
        <p className="mt-0.5 text-[13px] text-text-secondary">Choose all that apply.</p>
        <div className="mt-3 flex flex-wrap gap-2" role="group" aria-label="Extended properties">
          {extended.map((item) => {
            const on = form.extendedPropertyIds.includes(item.id);
            return (
              <button
                key={item.id}
                type="button"
                aria-pressed={on}
                onClick={() => toggleExtended(item.id)}
                className={clsx(
                  "min-h-10 rounded-full border px-3.5 text-[13px] font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                  on ? "border-brand-500 bg-brand-50 text-brand-700" : "border-border-strong text-text-primary hover:bg-surface-sunken",
                )}
              >
                {on && <CheckCircle2 className="-ml-1 mr-1.5 inline size-3.5" aria-hidden />}
                {item.label}
              </button>
            );
          })}
          <button type="button" onClick={() => props.manage("EXTENDED_PROPERTY", "extendedPropertyIds")} className="min-h-10 px-2 text-[13px] font-medium text-brand-600 hover:underline">
            Edit list
          </button>
        </div>
      </section>
    </div>
  );
}

function DispensingReadiness({ missing }: { missing: string[] }) {
  const ready = missing.length === 0;
  return (
    <div className={clsx("flex items-start gap-2.5 rounded-lg px-3.5 py-2.5 text-[13.5px]", ready ? "bg-success-50 text-success-600" : "bg-amber-50 text-amber-600")}>
      {ready ? <CheckCircle2 className="mt-0.5 size-4 shrink-0" aria-hidden /> : <CircleAlert className="mt-0.5 size-4 shrink-0" aria-hidden />}
      <span>{ready ? "Ready to dispense." : `Not ready to dispense yet. Still needed: ${missing.join(", ")}.`}</span>
    </div>
  );
}

export function PackTab({ form, set, errors, lookup, isNew }: TabProps & { isNew: boolean }) {
  const selling = sellingPrice(form.packCost, form.markupPercent);
  return (
    <div className="space-y-6">
      <Section title="Pack">
        <TextField field="packSize" label="Pack size" form={form} set={set} errors={errors} inputMode="decimal" hint="How many are in one pack, e.g. 56 or 240." />
        <LookupField {...lookup("PACK_TYPE", "packTypeId", "Pack type")} />
        <Select
          label="Stock is counted in"
          value={form.stockUnit}
          disabled={!isNew}
          options={STOCK_UNITS}
          onChange={(e) => set("stockUnit", e.target.value as typeof form.stockUnit)}
          hint={isNew ? "The unit used when receiving and counting stock." : "Fixed once the product is saved, so past stock keeps its meaning."}
        />
        <TextField field="moq" label="MOQ (minimum order quantity)" form={form} set={set} errors={errors} inputMode="numeric" />
      </Section>

      <Section title="Pricing">
        <TextField field="packCost" label="Pack cost" prefix="R" form={form} set={set} errors={errors} inputMode="decimal" />
        <TextField field="markupPercent" label="Markup %" form={form} set={set} errors={errors} inputMode="decimal" />
        <div className="flex flex-col gap-1.5">
          <span className="text-[13px] font-medium text-text-primary">Selling price</span>
          <span className="flex h-11 items-center rounded-lg border border-dashed border-border-strong bg-surface-sunken px-3.5 font-mono text-[14px] tabular-nums text-text-primary">
            {selling === null ? <span className="font-sans text-[13px] text-text-secondary">Enter a pack cost</span> : formatRand(selling)}
          </span>
          <span className="text-[12.5px] text-text-secondary">Pack cost plus the markup.</span>
        </div>
        <LookupField {...lookup("CONTRACT", "contractId", "Contract")} />
        <CheckField label="VAT exempt" checked={form.vatExempt} onChange={(v) => set("vatExempt", v)} />
        <CheckField label="Break pack" hint="Packs may be opened and issued in smaller amounts." checked={form.breakPack} onChange={(v) => set("breakPack", v)} />
      </Section>
    </div>
  );
}

const SCHEDULES = Array.from({ length: 9 }, (_, n) => ({ value: String(n), label: String(n) }));

export function DispensingTab({ form, set, errors, lookup }: TabProps) {
  const scheduleNumber = form.schedule === "" ? null : Number(form.schedule);
  return (
    <div className="space-y-6">
      <Section title="How it is given">
        <LookupField {...lookup("ROUTE", "routeId", "Route (MOA)")} />
        <LookupField {...lookup("DIRECTION", "directionId", "Direction")} />
        <LookupField {...lookup("ADMINISTRATION_UNIT", "administrationUnitId", "Administration unit")} />
        <ChoiceField
          label="Schedule"
          value={form.schedule}
          options={SCHEDULES}
          onChange={(v) => set("schedule", v)}
          error={errors.schedule}
          hint={scheduleNumber !== null && scheduleNumber >= 5 ? "Schedule 5 and 6 movements are written in the scheduled register." : "0 means unscheduled."}
          wide
        />
      </Section>
      <Section title="Storage">
        <LookupField {...lookup("STORAGE_TEMPERATURE", "storageTemperatureId", "Storage temperature")} />
        <TextField field="storageConditions" label="Special storage conditions" form={form} set={set} errors={errors} maxLength={200} hint="e.g. Keep away from light" />
      </Section>
      <Section title="Flags">
        <CheckField label="Injectable" checked={form.injectable} onChange={(v) => set("injectable", v)} />
        <CheckField label="Paediatric" checked={form.paediatric} onChange={(v) => set("paediatric", v)} />
        <CheckField label="Pregnancy" hint="Cannot be prescribed during pregnancy." checked={form.pregnancy} onChange={(v) => set("pregnancy", v)} />
      </Section>
    </div>
  );
}

export function ClassificationTab({ form, set, errors, lookup, lookups }: TabProps) {
  return (
    <div className="space-y-6">
      <Section title="Type">
        <ChoiceField label="Product type" value={form.productType} options={PRODUCT_TYPES} allowNone={false} onChange={(v) => set("productType", v || "DRUG")} />
        <ChoiceField label="Order type" value={form.orderType} options={ORDER_TYPES} onChange={(v) => set("orderType", v)} wide />
      </Section>
      <Section title="Groups">
        <TextField field="atcCode" label="ATC" form={form} set={set} errors={errors} maxLength={20} list="catalogue-atc-codes" hint="Anatomical Therapeutic Chemical code, e.g. J05AF." />
        <datalist id="catalogue-atc-codes">
          {lookups.atcCodes.map((code) => <option key={code} value={code} />)}
        </datalist>
        <LookupField {...lookup("GROUP_1", "group1Id", "Group 1")} />
        <LookupField {...lookup("GROUP_2", "group2Id", "Group 2")} />
        <LookupField {...lookup("CATEGORY", "categoryId", "Category")} />
        <LookupField {...lookup("RESTRICTION", "restrictionId", "Restriction")} />
      </Section>
      <Section title="Formulary">
        <LookupField {...lookup("FORMULARY_LEVEL", "formularyLevelId", "Formulary level")} />
        <LookupField {...lookup("EML_STATUS", "emlStatusId", "EML status")} />
        <CheckField label="Institution" hint="Kept by the institution." checked={form.institution} onChange={(v) => set("institution", v)} />
        <CheckField label="Institution formulary" checked={form.institutionFormulary} onChange={(v) => set("institutionFormulary", v)} />
      </Section>
      <Section title="Ranking">
        <ChoiceField label="VEN" value={form.ven} options={VEN_CLASSES} onChange={(v) => set("ven", v)} wide />
        <ChoiceField label="ABC" value={form.abc} options={ABC_CLASSES} onChange={(v) => set("abc", v)} wide />
      </Section>
    </div>
  );
}

export function StockTab(props: TabProps & {
  facilities: Array<{ id: string; name: string }>;
  facilityId: string;
  onFacility: (id: string) => void;
  facilityName: string;
  /** On hand at this clinic, in the stock unit. */
  onHand: number;
  isNew: boolean;
}) {
  const { form, set, errors, lookup, onHand } = props;
  const calculated = calculateLevels(form, onHand);
  const minimum = form.minimum.trim() === "" ? null : Number(form.minimum);
  const maximum = form.maximum.trim() === "" ? null : Number(form.maximum);
  // Tshwane: ShortStock = Min > On hand, Overstock = Max < On hand.
  const level = minimum !== null && onHand < minimum ? "short" : maximum !== null && onHand > maximum ? "over" : null;
  const applyCalculated = () => {
    if (!calculated) return;
    set("safetyStock", String(calculated.safety));
    set("minimum", String(calculated.minimum));
    set("maximum", String(calculated.maximum));
  };
  return (
    <div className="space-y-6">
      <Section title="Status" description="An inactive product is kept on file but cannot be received or dispensed.">
        <ChoiceField
          label="Status"
          value={form.active ? "ACTIVE" : "INACTIVE"}
          options={[{ value: "ACTIVE", label: "Active" }, { value: "INACTIVE", label: "Inactive" }]}
          allowNone={false}
          onChange={(v) => set("active", v !== "INACTIVE")}
        />
        <ChoiceField label="Re-order status" value={form.reorderStatus} options={REORDER_STATUSES} onChange={(v) => set("reorderStatus", v)} />
        <CheckField label="Do not trigger reorder alerts" checked={form.noReorderAlerts} onChange={(v) => set("noReorderAlerts", v)} />
      </Section>

      <section className="rounded-xl border border-border-subtle bg-surface-sunken/50 p-4 sm:p-5">
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div>
            <h3 className="text-[14px] font-semibold text-text-primary">Stock at {props.facilityName}</h3>
            <p className="mt-0.5 text-[13px] text-text-secondary">These settings belong to one clinic. Choose another clinic to see its own.</p>
          </div>
          {props.facilities.length > 1 && (
            <div className="w-full sm:w-64">
              <Select label="Clinic" value={props.facilityId} options={props.facilities.map((f) => ({ value: f.id, label: f.name }))} onChange={(e) => props.onFacility(e.target.value)} />
            </div>
          )}
        </div>
        <div className="mt-4 space-y-6">
          {!props.isNew && (
            <div className="flex flex-wrap items-center gap-x-8 gap-y-2 rounded-lg border border-border-subtle bg-surface-raised px-4 py-3">
              <Result label="On hand" value={onHand} />
              <Result label="Order quantity" value={maximum === null ? 0 : Math.max(maximum - onHand, 0)} />
              {level && (
                <span className={level === "short" ? "rounded-full bg-amber-50 px-2.5 py-1 text-[12.5px] font-semibold text-amber-600" : "rounded-full bg-ink-100 px-2.5 py-1 text-[12.5px] font-semibold text-ink-600"}>
                  {level === "short" ? "Short stock: below the minimum" : "Overstock: above the maximum"}
                </span>
              )}
              <span className="text-[12.5px] text-text-secondary">Order quantity tops stock up to the maximum.</span>
            </div>
          )}
          <Section title="Shelf">
            <CheckField label={`Stocked at ${props.facilityName}`} hint="Shows on this clinic's stock and reorder lists." checked={form.stocked} onChange={(v) => set("stocked", v)} />
            <LookupField {...lookup("BIN_LOCATION", "binLocationId", "Bin location")} />
          </Section>
          <Section title="Levels" description="Reordering suggests topping stock up to the maximum once it falls to the minimum.">
            <TextField field="minimum" label="Minimum" form={form} set={set} errors={errors} inputMode="numeric" />
            <TextField field="maximum" label="Maximum" form={form} set={set} errors={errors} inputMode="numeric" />
            <TextField field="safetyStock" label="Safety stock" form={form} set={set} errors={errors} inputMode="numeric" />
            <TextField field="leadTimeDays" label="Lead time (days)" form={form} set={set} errors={errors} inputMode="numeric" />
            <TextField field="reviewPeriodDays" label="Review period (days)" form={form} set={set} errors={errors} inputMode="numeric" />
            <TextField field="orderCycleDays" label="Order cycle (days)" form={form} set={set} errors={errors} inputMode="numeric" />
            <TextField field="reorderPoint" label="Reorder point" form={form} set={set} errors={errors} inputMode="decimal" />
            <TextField field="safetyFactor" label="Safety factor" form={form} set={set} errors={errors} inputMode="decimal" />
            <CheckField label="Enable auto return" checked={form.autoReturn} onChange={(v) => set("autoReturn", v)} />
          </Section>

          <section className="rounded-lg border border-border-subtle bg-surface-raised p-4">
            <h3 className="flex items-center gap-2 text-[14px] font-semibold text-text-primary">
              <Calculator className="size-4 text-text-secondary" aria-hidden />
              Level calculator
            </h3>
            <p className="mt-0.5 text-[13px] text-text-secondary">Works out safety stock, minimum and maximum from monthly use, its spread, the lead time and the review period above.</p>
            <div className="mt-4 grid grid-cols-1 gap-4 sm:grid-cols-3">
              <TextField field="avgMonthlyConsumption" label="Average monthly use" form={form} set={set} errors={errors} inputMode="decimal" />
              <TextField field="stdDeviation" label="Standard deviation (σ)" form={form} set={set} errors={errors} inputMode="decimal" />
            </div>
            <div className="mt-4">
              <ChoiceField label="Service level" value={form.serviceLevelZ} options={SERVICE_LEVELS} onChange={(v) => set("serviceLevelZ", v)} wide />
            </div>
            {calculated ? (
              <div className="mt-4 flex flex-wrap items-center gap-x-6 gap-y-3">
                <Result label="Safety" value={calculated.safety} />
                <Result label="Minimum" value={calculated.minimum} />
                <Result label="Maximum" value={calculated.maximum} />
                {!props.isNew && <Result label="Order qty" value={calculated.orderQuantity} />}
                <Button variant="secondary" onClick={applyCalculated}>Apply calculated values</Button>
                <p className="w-full font-mono text-[12px] text-text-secondary">{calculated.formula}</p>
              </div>
            ) : (
              <p className="mt-4 text-[13px] text-text-secondary">Enter the average monthly use, its spread, the service level, lead time or review period to calculate.</p>
            )}
          </section>
        </div>
      </section>
    </div>
  );
}

function Result({ label, value }: { label: string; value: number }) {
  return (
    <div>
      <div className="text-[12px] font-medium uppercase tracking-wide text-text-secondary">{label}</div>
      <div className="font-mono text-[20px] tabular-nums text-text-primary">{value}</div>
    </div>
  );
}
