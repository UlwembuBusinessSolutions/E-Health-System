import { lazy, Suspense } from "react";
import { Navigate, Route, Routes, useLocation } from "react-router-dom";
const FindOrganizationScreen = lazy(() => import("@/auth/FindOrganizationScreen").then((module) => ({ default: module.FindOrganizationScreen })));
const LoginScreen = lazy(() => import("@/auth/LoginScreen").then((module) => ({ default: module.LoginScreen })));
const ForgotPasswordScreen = lazy(() => import("@/auth/ForgotPasswordScreen").then((module) => ({ default: module.ForgotPasswordScreen })));
const SsoCallbackPage = lazy(() => import("@/auth/SsoCallbackPage").then((module) => ({ default: module.SsoCallbackPage })));
const RequireAuth = lazy(() => import("@/auth/RequireAuth").then((module) => ({ default: module.RequireAuth })));
const RequireRole = lazy(() => import("@/auth/RequireRole").then((module) => ({ default: module.RequireRole })));
const AddStaffScreen = lazy(() => import("@/staff/AddStaffScreen").then((module) => ({ default: module.AddStaffScreen })));
const EditStaffScreen = lazy(() => import("@/staff/EditStaffScreen").then((module) => ({ default: module.EditStaffScreen })));
const StaffListPage = lazy(() => import("@/staff/StaffListPage").then((module) => ({ default: module.StaffListPage })));
const PatientSearchPage = lazy(() => import("@/patient/PatientSearchPage").then((module) => ({ default: module.PatientSearchPage })));
const AddNewPatientPage = lazy(() => import("@/patient/AddNewPatientPage").then((module) => ({ default: module.AddNewPatientPage })));
const AddNewVisitPage = lazy(() => import("@/patient/AddNewVisitPage").then((module) => ({ default: module.AddNewVisitPage })));
const PatientsVisitsPage = lazy(() => import("@/patient/PatientsVisitsPage").then((module) => ({ default: module.PatientsVisitsPage })));
const PatientDetailPage = lazy(() => import("@/patient/PatientDetailPage").then((module) => ({ default: module.PatientDetailPage })));
const QueuePage = lazy(() => import("@/queue/QueuePage").then((module) => ({ default: module.QueuePage })));
const TicketPrintPage = lazy(() => import("@/queue/TicketPrintPage").then((module) => ({ default: module.TicketPrintPage })));
const VitalsIntakePage = lazy(() => import("@/queue/VitalsIntakePage").then((module) => ({ default: module.VitalsIntakePage })));
const NotificationsPage = lazy(() => import("@/app/NotificationsPage").then((module) => ({ default: module.NotificationsPage })));
const ReferralsPage = lazy(() => import("@/app/ReferralsPage").then((module) => ({ default: module.ReferralsPage })));
const ReceptionPage = lazy(() => import("@/reception/ReceptionPage").then((module) => ({ default: module.ReceptionPage })));
const SyncCenterPage = lazy(() => import("@/offline/SyncCenterPage").then((module) => ({ default: module.SyncCenterPage })));
const OfflineRegistrationPage = lazy(() => import("@/patient/OfflineRegistrationPage").then((module) => ({ default: module.OfflineRegistrationPage })));
const ReceptionLayout = lazy(() => import("@/reception/ReceptionLayout").then((module) => ({ default: module.ReceptionLayout })));
const ManualTokenPage = lazy(() => import("@/reception/ManualTokenPage").then((module) => ({ default: module.ManualTokenPage })));
const VitalsPage = lazy(() => import("@/clinical/VitalsPage").then((module) => ({ default: module.VitalsPage })));
const PatientCarePage = lazy(() => import("@/clinical/patient-care/PatientCarePage").then((module) => ({ default: module.PatientCarePage })));
const MedicinesAllergiesPage = lazy(() => import("@/clinical/reference/MedicinesAllergiesPage").then((module) => ({ default: module.MedicinesAllergiesPage })));
const GeneratePrescriptionPage = lazy(() => import("@/clinical/prescribe/GeneratePrescriptionPage").then((module) => ({ default: module.GeneratePrescriptionPage })));
const PrescriptionLabelsPrintPage = lazy(() => import("@/clinical/prescribe/MedicineLabel").then((module) => ({ default: module.PrescriptionLabelsPrintPage })));
const VitalsPrintPage = lazy(() => import("@/patient/VitalsPrintPage").then((module) => ({ default: module.VitalsPrintPage })));
const ProgressNotesPrintPage = lazy(() => import("@/clinical/patient-care/ProgressNotes").then((module) => ({ default: module.ProgressNotesPrintPage })));
const OrganizationSettingsPage = lazy(() => import("@/settings/OrganizationSettingsPage").then((module) => ({ default: module.OrganizationSettingsPage })));
const AuditTrailPage = lazy(() => import("@/audit/AuditTrailPage").then((module) => ({ default: module.AuditTrailPage })));
const AppointmentsPage = lazy(() => import("@/appointments/AppointmentsPage").then((module) => ({ default: module.AppointmentsPage })));
const PatientLoginScreen = lazy(() => import("@/patient-portal/PatientLoginScreen").then((module) => ({ default: module.PatientLoginScreen })));
const PatientForgotPasswordScreen = lazy(() => import("@/patient-portal/PatientForgotPasswordScreen").then((module) => ({ default: module.PatientForgotPasswordScreen })));
const PatientRegisterScreen = lazy(() => import("@/patient-portal/PatientRegisterScreen").then((module) => ({ default: module.PatientRegisterScreen })));
const PatientPortalPage = lazy(() => import("@/patient-portal/PatientPortalPage").then((module) => ({ default: module.PatientPortalPage })));
const PatientBookingPage = lazy(() => import("@/patient-portal/PatientBookingPage").then((module) => ({ default: module.PatientBookingPage })));
const RequirePatientPortalAuth = lazy(() => import("@/patient-portal/RequirePatientPortalAuth").then((module) => ({ default: module.RequirePatientPortalAuth })));
const TenantHomePage = lazy(() => import("@/tenant-site/TenantHomePage").then((module) => ({ default: module.TenantHomePage })));
const AppShell = lazy(() => import("./AppShell").then((module) => ({ default: module.AppShell })));
const AddProductPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.AddProductPage })));
const CatalogueListPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.CatalogueListPage })));
const CatalogueListsPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.CatalogueListsPage })));
const ProductEditorPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.ProductEditorPage })));
const DispensingQueuePage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.DispensingQueuePage })));
const DispensingListPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.DispensingListPage })));
const DispenseOrderPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.DispenseOrderPage })));
const LedgerPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.LedgerPage })));
const ImportPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.ImportPage })));
const OpeningStockPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.OpeningStockPage })));
const PharmacyLayout = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.PharmacyLayout })));
const PharmacyOverviewPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.PharmacyOverviewPage })));
const PrescriptionPrintPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.PrescriptionPrintPage })));
const ReceiveStockPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.ReceiveStockPage })));
const ReorderPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.ReorderPage })));
const ScheduleRegisterPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.ScheduleRegisterPage })));
const StockCountPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.StockCountPage })));
const StockPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.StockPage })));
const SuppliersPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.SuppliersPage })));
const SupplierFormPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.SupplierFormPage })));
const SupplierViewPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.SupplierViewPage })));
const DemandersPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.DemandersPage })));
const DemanderFormPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.DemanderFormPage })));
const DemanderViewPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.DemanderViewPage })));
const CostCentresPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.CostCentresPage })));
const RequisitionsPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.RequisitionsPage })));
const RequisitionFormPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.RequisitionFormPage })));
const RequisitionDetailPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.RequisitionDetailPage })));
const IssueRequisitionPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.IssueRequisitionPage })));
const PurchaseOrdersPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.PurchaseOrdersPage })));
const PurchaseOrderFormPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.PurchaseOrderFormPage })));
const PurchaseOrderDetailPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.PurchaseOrderDetailPage })));
const ReceiveOrdersPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.ReceiveOrdersPage })));
const ReceiveDeliveryPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.ReceiveDeliveryPage })));
const GrnPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.GrnPage })));
const WithPageLoading = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.WithPageLoading })));
const DashboardPage = lazy(() => import("./DashboardPage").then((module) => ({ default: module.DashboardPage })));
const PlatformRoot = lazy(() => import("@/platform/PlatformRoot").then((module) => ({ default: module.PlatformRoot })));
const PlatformLoginScreen = lazy(() => import("@/platform/PlatformLoginScreen").then((module) => ({ default: module.PlatformLoginScreen })));
const RequirePlatformAuth = lazy(() => import("@/platform/RequirePlatformAuth").then((module) => ({ default: module.RequirePlatformAuth })));
const PlatformShell = lazy(() => import("@/platform/components/PlatformShell").then((module) => ({ default: module.PlatformShell })));
const OverviewPage = lazy(() => import("@/platform/OverviewPage").then((module) => ({ default: module.OverviewPage })));
const OrganizationsPage = lazy(() => import("@/platform/OrganizationsPage").then((module) => ({ default: module.OrganizationsPage })));
const OrganizationDetailPage = lazy(() => import("@/platform/OrganizationDetailPage").then((module) => ({ default: module.OrganizationDetailPage })));
const OrganizationRolePermissionsPage = lazy(() => import("@/platform/OrganizationRolePermissionsPage").then((module) => ({ default: module.OrganizationRolePermissionsPage })));
const ProvisionOrganizationScreen = lazy(() => import("@/platform/ProvisionOrganizationScreen").then((module) => ({ default: module.ProvisionOrganizationScreen })));
const AddOrganizationAdminScreen = lazy(() => import("@/platform/AddOrganizationAdminScreen").then((module) => ({ default: module.AddOrganizationAdminScreen })));
const AddClinicScreen = lazy(() => import("@/platform/AddClinicScreen").then((module) => ({ default: module.AddClinicScreen })));
const UsersPage = lazy(() => import("@/platform/UsersPage").then((module) => ({ default: module.UsersPage })));
const CreateOperatorScreen = lazy(() => import("@/platform/CreateOperatorScreen").then((module) => ({ default: module.CreateOperatorScreen })));
const AuditPage = lazy(() => import("@/platform/AuditPage").then((module) => ({ default: module.AuditPage })));
const ModuleEntitlementMatrixPage = lazy(() => import("@/platform/ModuleEntitlementMatrixPage").then((module) => ({ default: module.ModuleEntitlementMatrixPage })));
const CreateOrganizationStaffPage = lazy(() => import("@/platform/CreateOrganizationStaffPage").then((module) => ({ default: module.CreateOrganizationStaffPage })));
const PurchasingPurchaseOrdersPage = lazy(() => import("./pharmacyPages").then((module) => ({ default: module.PurchasingPurchaseOrdersPage })));

// A moved page's old address: same query string (?fromToken=) and the same
// navigation state (the Sync page's "correct & resend" values) as the link had.
function RedirectKeepingState({ to }: { to: string }) {
  const location = useLocation();
  return <Navigate to={{ pathname: to, search: location.search }} state={location.state} replace />;
}

export function AppRouter() {
  return (
    <Suspense fallback={<div className="p-6 text-sm text-slate-500" role="status">Loading page…</div>}>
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
        path="/print/ticket/:tokenId"
        element={
          <RequireAuth>
            <TicketPrintPage />
          </RequireAuth>
        }
      />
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
        <Route path="security" element={<Navigate to="/app/settings?section=authenticator" replace />} />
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
        <Route path="registration/offline-new-patient" element={<OfflineRegistrationPage />} />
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
        <Route path="reception/dashboard" element={<ReceptionPage />} />
        <Route path="notifications" element={<NotificationsPage />} />
        <Route path="referrals" element={<ReferralsPage />} />
        <Route path="sync" element={<SyncCenterPage />} />
        <Route path="vitals-intake" element={<VitalsIntakePage />} />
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
          <Route path="dispensing" element={<DispensingListPage />} />
          <Route path="dispensing/queue" element={<DispensingQueuePage />} />
          <Route path="dispensing/:prescriptionId" element={<DispenseOrderPage />} />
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
          <Route path="purchasing" element={<PurchasingPurchaseOrdersPage />} />
          <Route path="purchase-orders/new" element={<PurchaseOrderFormPage key="new" />} />
          <Route path="purchase-orders/:orderId" element={<PurchaseOrderDetailPage />} />
          <Route path="purchase-orders/:orderId/edit" element={<PurchaseOrderFormPage />} />
          <Route path="purchase-orders/:orderId/receive" element={<ReceiveDeliveryPage />} />
          <Route path="receive-orders" element={<ReceiveOrdersPage />} />
          <Route path="grns/:receiptId" element={<GrnPage />} />
          <Route path="reorder" element={<ReorderPage />} />
          <Route path="purchase-orders" element={<PurchaseOrdersPage />} />
          <Route path="ledger" element={<LedgerPage />} />
          <Route path="counts" element={<StockCountPage />} />
          <Route path="register" element={<ScheduleRegisterPage />} />
          <Route path="import" element={<ImportPage />} />
          <Route path="opening-stock" element={<OpeningStockPage />} />
        </Route>
        <Route
          path="settings"
          element={<OrganizationSettingsPage />}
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
          <Route path="staff/new" element={<CreateOrganizationStaffPage />} />
          <Route path="users" element={<UsersPage />} />
          <Route path="users/new" element={<CreateOperatorScreen />} />
          <Route path="audit" element={<AuditPage />} />
          <Route path="modules" element={<ModuleEntitlementMatrixPage />} />
        </Route>
      </Route>
      <Route path="/" element={<Navigate to="/login" replace />} />
      <Route path="*" element={<Navigate to="/login" replace />} />
    </Routes>
    </Suspense>
  );
}
