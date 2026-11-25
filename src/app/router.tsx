import { Navigate, Route, Routes, useLocation } from "react-router-dom";
import { FindOrganizationScreen } from "@/auth/FindOrganizationScreen";
import { LoginScreen } from "@/auth/LoginScreen";
import { ForgotPasswordScreen } from "@/auth/ForgotPasswordScreen";
import { SsoCallbackPage } from "@/auth/SsoCallbackPage";
import { RequireAuth } from "@/auth/RequireAuth";
import { RequireRole } from "@/auth/RequireRole";
import { AddStaffScreen } from "@/staff/AddStaffScreen";
import { EditStaffScreen } from "@/staff/EditStaffScreen";
import { StaffListPage } from "@/staff/StaffListPage";
import { PatientSearchPage } from "@/patient/PatientSearchPage";
import { AddNewPatientPage } from "@/patient/AddNewPatientPage";
import { AddNewVisitPage } from "@/patient/AddNewVisitPage";
import { PatientsVisitsPage } from "@/patient/PatientsVisitsPage";
import { PatientDetailPage } from "@/patient/PatientDetailPage";
import { QueuePage } from "@/queue/QueuePage";
import { ReceptionLayout } from "@/reception/ReceptionLayout";
import { ManualTokenPage } from "@/reception/ManualTokenPage";
import { VitalsPage } from "@/clinical/VitalsPage";
import { PatientCarePage } from "@/clinical/patient-care/PatientCarePage";
import { MedicinesAllergiesPage } from "@/clinical/reference/MedicinesAllergiesPage";
import { GeneratePrescriptionPage } from "@/clinical/prescribe/GeneratePrescriptionPage";
import { PrescriptionLabelsPrintPage } from "@/clinical/prescribe/MedicineLabel";
import { VitalsPrintPage } from "@/patient/VitalsPrintPage";
import { ProgressNotesPrintPage } from "@/clinical/patient-care/ProgressNotes";
import { OrganizationSettingsPage } from "@/settings/OrganizationSettingsPage";
import { AuditTrailPage } from "@/audit/AuditTrailPage";
import { AppointmentsPage } from "@/appointments/AppointmentsPage";
import { PatientLoginScreen } from "@/patient-portal/PatientLoginScreen";
import { PatientForgotPasswordScreen } from "@/patient-portal/PatientForgotPasswordScreen";
import { PatientRegisterScreen } from "@/patient-portal/PatientRegisterScreen";
import { PatientPortalPage } from "@/patient-portal/PatientPortalPage";
import { PatientBookingPage } from "@/patient-portal/PatientBookingPage";
import { RequirePatientPortalAuth } from "@/patient-portal/RequirePatientPortalAuth";
import { TenantHomePage } from "@/tenant-site/TenantHomePage";
import { AppShell } from "./AppShell";
import {
  AddProductPage,
  CatalogueListPage,
  CatalogueListsPage,
  ProductEditorPage,
  DispensingQueuePage,
  LedgerPage,
  ImportPage,
  OpeningStockPage,
  PharmacyLayout,
  PharmacyOverviewPage,
  PrescriptionPrintPage,
  ReceiveStockPage,
  ReorderPage,
  ScheduleRegisterPage,
  StockCountPage,
  StockPage,
  SuppliersPage,
  SupplierFormPage,
  SupplierViewPage,
  DemandersPage,
  DemanderFormPage,
  DemanderViewPage,
  CostCentresPage,
  RequisitionsPage,
  RequisitionFormPage,
  RequisitionDetailPage,
  IssueRequisitionPage,
  PurchaseOrdersPage,
  PurchaseOrderFormPage,
  PurchaseOrderDetailPage,
  ReceiveOrdersPage,
  ReceiveDeliveryPage,
  GrnPage,
  WithPageLoading,
} from "./pharmacyPages";
import { DashboardPage } from "./DashboardPage";
import { PlatformRoot } from "@/platform/PlatformRoot";
import { PlatformLoginScreen } from "@/platform/PlatformLoginScreen";
import { RequirePlatformAuth } from "@/platform/RequirePlatformAuth";
import { PlatformShell } from "@/platform/components/PlatformShell";
import { OverviewPage } from "@/platform/OverviewPage";
import { OrganizationsPage } from "@/platform/OrganizationsPage";
import { OrganizationDetailPage } from "@/platform/OrganizationDetailPage";
import { OrganizationRolePermissionsPage } from "@/platform/OrganizationRolePermissionsPage";
import { ProvisionOrganizationScreen } from "@/platform/ProvisionOrganizationScreen";
import { AddOrganizationAdminScreen } from "@/platform/AddOrganizationAdminScreen";
import { AddClinicScreen } from "@/platform/AddClinicScreen";
import { UsersPage } from "@/platform/UsersPage";
import { CreateOperatorScreen } from "@/platform/CreateOperatorScreen";
import { AuditPage } from "@/platform/AuditPage";
import { ModuleEntitlementMatrixPage } from "@/platform/ModuleEntitlementMatrixPage";
import { SyncCenterPage } from "@/offline/SyncCenterPage"; // OFFLINE
import { SecurityPage } from "@/auth/SecurityPage";

// A moved page's old address: same query string (?fromToken=) and the same
// navigation state (the Sync page's "correct & resend" values) as the link had.
function RedirectKeepingState({ to }: { to: string }) {
  const location = useLocation();
  return <Navigate to={{ pathname: to, search: location.search }} state={location.state} replace />;
}

export function AppRouter() {
  return (
    <Routes>
      {/* No tenant slug here — this is the gate a bare/bookmarked /login
          lands on, which exists only to redirect into /org/:tenantSlug/login
          once someone types their organisation. Real sign-in never happens
          on this route. */}
      <Route path="/login" element={<FindOrganizationScreen />} />
      {/* The tenant's public front door — logo/description/contact info
          from PublicOrganizationController, no session required. */}
      <Route path="/org/:tenantSlug" element={<TenantHomePage />} />
      <Route path="/org/:tenantSlug/login" element={<LoginScreen />} />
      {/* Where a completed Microsoft sign-in lands. */}
      <Route path="/org/:tenantSlug/sso/callback" element={<SsoCallbackPage />} />
      <Route path="/org/:tenantSlug/forgot-password" element={<ForgotPasswordScreen />} />
      {/* The patient portal's own identity space. */}
      <Route path="/org/:tenantSlug/patient/login" element={<PatientLoginScreen />} />
      <Route path="/org/:tenantSlug/patient/forgot-password" element={<PatientForgotPasswordScreen />} />
      <Route path="/org/:tenantSlug/patient/register" element={<PatientRegisterScreen />} />
      <Route path="/org/:tenantSlug/patient/book" element={<RequirePatientPortalAuth><PatientBookingPage /></RequirePatientPortalAuth>} />
      <Route
        path="/org/:tenantSlug/patient/portal"
        element={
          <RequirePatientPortalAuth>
            <PatientPortalPage />
          </RequirePatientPortalAuth>
        }
      />
      {/* Deliberately outside AppShell — print targets. */}
      <Route
        path="/print/vitals/:assessmentId"
        element={
          <RequireAuth>
            <VitalsPrintPage />
          </RequireAuth>
        }
      />
      <Route
        path="/print/prescription-labels/:prescriptionId"
        element={
          <RequireAuth>
            <PrescriptionLabelsPrintPage />
          </RequireAuth>
        }
      />
      <Route
        path="/print/progress-notes/:visitId"
        element={
          <RequireAuth>
            <ProgressNotesPrintPage />
          </RequireAuth>
        }
      />
      <Route
        path="/print/prescription/:prescriptionId"
        element={
          <RequireAuth>
            <WithPageLoading>
              <PrescriptionPrintPage />
            </WithPageLoading>
          </RequireAuth>
        }
      />
      {/* The tenant app shell. */}
      <Route
        path="/app"
        element={
          <RequireAuth>
            <AppShell />
          </RequireAuth>
        }
      >
        <Route index element={<DashboardPage />} />
        <Route path="security" element={<SecurityPage />} />
        <Route
          path="staff"
          element={
            <RequireRole role="ORG_ADMIN">
              <StaffListPage />
            </RequireRole>
          }
        />
        <Route
          path="staff/new"
          element={
            <RequireRole role="ORG_ADMIN">
              <AddStaffScreen />
            </RequireRole>
          }
        />
        <Route
          path="staff/:staffId/edit"
          element={
            <RequireRole role="ORG_ADMIN">
              <EditStaffScreen />
            </RequireRole>
          }
        />
        {/* No RequireRole — registering and finding a patient is front-line
            reception/clinical work, not admin territory. */}
        <Route path="patients" element={<PatientSearchPage />} />
        {/* Patient Registration -> Add new patient. The old address still works
            (a redirect keeping ?fromToken= and the offline "correct & resend" state). */}
        <Route path="registration" element={<Navigate to="new-patient" replace />} />
        <Route path="registration/new-patient" element={<AddNewPatientPage />} />
        <Route path="registration/new-visit" element={<AddNewVisitPage />} />
        <Route path="registration/visits" element={<PatientsVisitsPage />} />
        <Route path="patients/new" element={<RedirectKeepingState to="/app/registration/new-patient" />} />
        <Route path="patients/:id" element={<PatientDetailPage />} />
        {/* Reception management: the queue and the manual token desk. */}
        <Route path="reception" element={<ReceptionLayout />}>
          <Route index element={<Navigate to="queue" replace />} />
          <Route path="queue" element={<QueuePage />} />
          <Route path="manual-token" element={<ManualTokenPage />} />
        </Route>
        <Route path="queue" element={<Navigate to="/app/reception/queue" replace />} />
        {/* OFFLINE: pending records on this device + conflicts needing a decision.
            No RequireRole — resolving a conflict is admin-only on the server. */}
        <Route path="sync" element={<SyncCenterPage />} />
        <Route path="appointments" element={<AppointmentsPage />} />
        {/* Clinical Services -> Vitals (Tshwane-style PHC vitals). No RequireRole —
            everyone can open it and look a visit up; only clinical staff get the
            form (VITALS_ROLES), and the server checks again on save. */}
        <Route path="clinical" element={<Navigate to="vitals" replace />} />
        {/* Clinical Services -> Patient Care: open to everyone like Vitals; only
            clinical staff can change anything (the page and the server check). */}
        <Route path="clinical/patient-care" element={<PatientCarePage />} />
        {/* ICD-10 conditions, Link medicine, Allergies: the page checks who may see and change them, and so does the server. */}
        <Route path="clinical/medicines-allergies" element={<MedicinesAllergiesPage />} />
        {/* Generate prescription for a visit (?visitId=), from Patient Care -> Consultation. */}
        <Route path="clinical/prescribe" element={<GeneratePrescriptionPage />} />
        <Route
          path="clinical/vitals"
          element={
            <VitalsPage />
          }
        />
        <Route path="vitals" element={<RedirectKeepingState to="/app/clinical/vitals" />} />
        <Route
          path="pharmacy"
          element={
            <WithPageLoading>
              <PharmacyLayout />
            </WithPageLoading>
          }
        >
          <Route index element={<PharmacyOverviewPage />} />
          <Route path="dispensing" element={<DispensingQueuePage />} />
          <Route path="stock" element={<StockPage />} />
          <Route path="products/new" element={<AddProductPage />} />
          <Route path="catalogue" element={<CatalogueListPage />} />
          <Route path="catalogue/new" element={<ProductEditorPage key="new" />} />
          <Route path="catalogue/lists" element={<CatalogueListsPage />} />
          <Route path="catalogue/:productId" element={<ProductEditorPage />} />
          <Route path="receive" element={<ReceiveStockPage />} />
          <Route path="suppliers" element={<SuppliersPage />} />
          <Route path="suppliers/new" element={<SupplierFormPage key="new" />} />
          <Route path="suppliers/:supplierId" element={<SupplierViewPage />} />
          <Route path="suppliers/:supplierId/edit" element={<SupplierFormPage />} />
          <Route path="demanders" element={<DemandersPage />} />
          <Route path="demanders/new" element={<DemanderFormPage key="new" />} />
          <Route path="demanders/:demanderId" element={<DemanderViewPage />} />
          <Route path="demanders/:demanderId/edit" element={<DemanderFormPage />} />
          <Route path="cost-centres" element={<CostCentresPage />} />
          <Route path="requisitions" element={<RequisitionsPage />} />
          <Route path="requisitions/new" element={<RequisitionFormPage key="new" />} />
          <Route path="requisitions/:requisitionId" element={<RequisitionDetailPage />} />
          <Route path="requisitions/:requisitionId/edit" element={<RequisitionFormPage />} />
          <Route path="requisitions/:requisitionId/issue" element={<IssueRequisitionPage />} />
          <Route path="purchase-orders" element={<PurchaseOrdersPage />} />
          <Route path="purchase-orders/new" element={<PurchaseOrderFormPage key="new" />} />
          <Route path="purchase-orders/:orderId" element={<PurchaseOrderDetailPage />} />
          <Route path="purchase-orders/:orderId/edit" element={<PurchaseOrderFormPage />} />
          <Route path="purchase-orders/:orderId/receive" element={<ReceiveDeliveryPage />} />
          <Route path="receive-orders" element={<ReceiveOrdersPage />} />
          <Route path="grns/:receiptId" element={<GrnPage />} />
          <Route path="reorder" element={<ReorderPage />} />
          <Route path="ledger" element={<LedgerPage />} />
          <Route path="counts" element={<StockCountPage />} />
          <Route path="register" element={<ScheduleRegisterPage />} />
          <Route path="import" element={<ImportPage />} />
          <Route path="opening-stock" element={<OpeningStockPage />} />
        </Route>
        <Route
          path="settings"
          element={
            <RequireRole role="ORG_ADMIN">
              <OrganizationSettingsPage />
            </RequireRole>
          }
        />
        <Route
          path="audit"
          element={
            <RequireRole role="ORG_ADMIN">
              <AuditTrailPage />
            </RequireRole>
          }
        />
      </Route>
      {/* Platform console — a completely separate identity space. */}
      <Route path="/platform" element={<PlatformRoot />}>
        <Route path="login" element={<PlatformLoginScreen />} />
        <Route
          element={
            <RequirePlatformAuth>
              <PlatformShell />
            </RequirePlatformAuth>
          }
        >
          <Route index element={<OverviewPage />} />
          <Route path="organizations" element={<OrganizationsPage />} />
          <Route path="organizations/new" element={<ProvisionOrganizationScreen />} />
          <Route path="organizations/:id" element={<OrganizationDetailPage />} />
          <Route path="organizations/:id/roles" element={<OrganizationRolePermissionsPage />} />
          <Route path="organizations/:id/admins/new" element={<AddOrganizationAdminScreen />} />
          <Route path="organizations/:id/facilities/new" element={<AddClinicScreen />} />
          <Route path="users" element={<UsersPage />} />
          <Route path="users/new" element={<CreateOperatorScreen />} />
          <Route path="audit" element={<AuditPage />} />
          <Route path="modules" element={<ModuleEntitlementMatrixPage />} />
        </Route>
      </Route>
      <Route path="/" element={<Navigate to="/login" replace />} />
      <Route path="*" element={<Navigate to="/login" replace />} />
    </Routes>
  );
}
