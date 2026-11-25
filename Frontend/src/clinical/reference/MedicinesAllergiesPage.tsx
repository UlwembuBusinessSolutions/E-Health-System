import { useSearchParams } from "react-router-dom";
import clsx from "clsx";
import { FolderTree, Pill, ShieldAlert } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { REFERENCE_EDIT_ROLES, REFERENCE_VIEW_ROLES } from "@/auth/roles";
import { Card } from "@/shared/components/Card";
import { PageHeader } from "@/shared/components/PageHeader";
import { AllergiesSettingsSection } from "@/settings/AllergiesSettingsSection";
import { Icd10ConditionsSection } from "@/settings/Icd10ConditionsSection";
import { Icd10LinkMedicineSection } from "@/settings/Icd10LinkMedicineSection";

type Tab = "link-medicine" | "conditions" | "allergies";
const TABS: Array<{ value: Tab; label: string; icon: typeof Pill; description: string }> = [
  { value: "link-medicine", label: "Link medicine", icon: Pill, description: "The Product Catalogue medicines each diagnosis is treated with. Generate Prescription offers these when the diagnosis is chosen." },
  { value: "conditions", label: "Conditions", icon: FolderTree, description: "The conditions diagnoses are grouped under." },
  { value: "allergies", label: "Allergies", icon: ShieldAlert, description: "The allergy list, and the catalogue medicines each allergy covers." },
];

// Clinical Services -> Medicines & allergies: the ICD-10 conditions, the
// medicines linked to each diagnosis and the allergy list, kept by the
// doctors and pharmacists (Tshwane has these under System Settings, which
// clinicians can't reach). Prescribers, pharmacists and admins can change
// them; nurses and other clinical staff can look. Every change is audited.
export function MedicinesAllergiesPage() {
  const { user } = useAuth();
  const [params, setParams] = useSearchParams();
  const tab: Tab = TABS.some((t) => t.value === params.get("tab")) ? (params.get("tab") as Tab) : "link-medicine";
  const canView = !!user && REFERENCE_VIEW_ROLES.has(user.role);
  const canEdit = !!user && REFERENCE_EDIT_ROLES.has(user.role);
  const current = TABS.find((t) => t.value === tab)!;

  return (
    <div className="mx-auto flex w-full max-w-6xl flex-col gap-5">
      <PageHeader
        title="Medicines & allergies"
        description={
          canEdit
            ? "Link medicines to diagnoses and keep the allergy list. Changes are recorded with your name."
            : "The medicines linked to each diagnosis and the allergy list. Doctors and pharmacists keep these lists."
        }
      />
      {!canView ? (
        <Card className="p-6 text-[14px] text-text-secondary">Only clinical and pharmacy staff can see the medicine and allergy lists.</Card>
      ) : (
        <>
          <div role="tablist" aria-label="Medicines & allergies" className="flex gap-1 overflow-x-auto border-b border-border-subtle [scrollbar-width:none]">
            {TABS.map((t) => (
              <button
                key={t.value}
                type="button"
                role="tab"
                aria-selected={tab === t.value}
                onClick={() => setParams({ tab: t.value }, { replace: true })}
                className={clsx(
                  "-mb-px inline-flex shrink-0 items-center gap-2 border-b-2 px-3.5 py-2.5 text-[13.5px] font-medium",
                  tab === t.value ? "border-brand-500 text-brand-600" : "border-transparent text-text-secondary hover:text-text-primary",
                )}
              >
                <t.icon className="size-4" aria-hidden />
                {t.label}
              </button>
            ))}
          </div>
          <Card className="p-5 sm:p-6">
            <p className="mb-4 text-[13.5px] text-text-secondary">{current.description}</p>
            {tab === "link-medicine" && <Icd10LinkMedicineSection canEdit={canEdit} />}
            {tab === "conditions" && <Icd10ConditionsSection canEdit={canEdit} />}
            {tab === "allergies" && <AllergiesSettingsSection canEdit={canEdit} />}
          </Card>
        </>
      )}
    </div>
  );
}
