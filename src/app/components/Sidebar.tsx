import { Fragment, useEffect, useState } from "react";
import { NavLink, useLocation, useNavigate } from "react-router-dom";
import { useQuery } from "@tanstack/react-query";
import clsx from "clsx";
import {
  BookOpenText,
  Bell,
  Building2,
  ChevronDown,
  ClipboardList,
  ClipboardPlus,
  Gauge,
  GitPullRequest,
  HeartPulse,
  LayoutDashboard,
  ListOrdered,
  LogOut,
  NotebookPen,
  PackageCheck,
  PackagePlus,
  Pill,
  ReceiptText,
  RefreshCw,
  Settings,
  Stethoscope,
  Ticket,
  TicketPlus,
  Truck,
  UserPlus,
  UserRound,
  UserRoundPlus,
  Users as UsersIcon,
  type LucideIcon,
} from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { getTenantSlug } from "@/shared/api/auth";
import { getOrganizationSelf } from "@/shared/api/organization";
import { CalendarDays } from "lucide-react";
import { BookOpenCheck } from "lucide-react";
import { REFERENCE_VIEW_ROLES } from "@/auth/roles";

function initials(firstName: string, lastName: string): string {
  return `${firstName.charAt(0)}${lastName.charAt(0)}`.toUpperCase();
}

// Mirrors V12__role_permissions.sql's APPT:VIEW/APPT:MANAGE grants exactly
// — every seeded role except Pharmacist and Social Worker holds one or the
// other. Same "don't hand out an entry point to a flow that will just 403"
// reasoning as CLINICAL_ROLES above; found missing entirely (every role saw
// this link, including the two with zero APPT permission) while verifying
// the appointment notes/clinical-dropdown/email feature.
const APPOINTMENT_ROLES = new Set([
  "ORG_ADMIN",
  "Facility Manager",
  "Admin Staff",
  "Doctor",
  "Professional Nurse",
  "Clinician",
  "Queue Marshall",
  "Compliance Officer",
  "Reporting Analyst",
  "Billing Administrator",
  "Occupational Health Practitioner",
]);

interface NavItem {
  to: string;
  label: string;
  icon: LucideIcon;
  end: boolean;
  // A section with sub-pages: the row opens and closes the list instead of navigating.
  // group puts a small heading above the first child of a group (Pharmacy ->
  // Distributors -> Suppliers).
  children?: Array<{ to: string; label: string; icon: LucideIcon; end?: boolean; group?: string }>;
}

const NAV_LINK_CLASSES = "group relative flex items-center gap-2.5 rounded-md px-3 py-2.5 text-[13.5px] font-medium transition-colors duration-150";

// A sidebar section with sub-pages (Reception -> Manual token, Queue
// management). Open whenever one of its pages is showing, and can be
// opened or closed by hand from anywhere else.
function NavSection({ item }: { item: NavItem & { children: NonNullable<NavItem["children"]> } }) {
  const { pathname } = useLocation();
  const inSection = pathname === item.to || pathname.startsWith(`${item.to}/`);
  const [open, setOpen] = useState(inSection);
  useEffect(() => {
    if (inSection) setOpen(true);
  }, [inSection]);
  const Icon = item.icon;
  const listId = `nav-${item.label.toLowerCase().replace(/\s+/g, "-")}`;
  return (
    <div>
      <button
        type="button"
        aria-expanded={open}
        aria-controls={listId}
        onClick={() => setOpen((value) => !value)}
        className={clsx(
          NAV_LINK_CLASSES,
          "w-full text-left",
          inSection ? "text-text-primary" : "text-text-secondary hover:bg-surface-sunken hover:text-text-primary",
        )}
      >
        <Icon className="size-4" aria-hidden />
        <span className="flex-1">{item.label}</span>
        <ChevronDown
          className={clsx("size-4 transition-transform duration-150", open ? "rotate-0" : "-rotate-90")}
          aria-hidden
        />
      </button>
      {open && (
        <div id={listId} className="ml-[21px] mt-0.5 flex flex-col gap-0.5 border-l border-border-subtle pl-2">
          {item.children.map(({ to, label, icon: ChildIcon, end, group }, index) => (
            <Fragment key={to}>
            {group && group !== item.children[index - 1]?.group && (
              <span className="px-2.5 pb-0.5 pt-2 text-[11px] font-semibold uppercase tracking-wide text-text-tertiary">{group}</span>
            )}
            <NavLink
              to={to}
              end={end}
              className={({ isActive }) =>
                clsx(
                  "relative flex items-center gap-2 rounded-md px-2.5 py-2 text-[13px] font-medium transition-colors duration-150",
                  isActive
                    ? "bg-brand-50 text-brand-700"
                    : "text-text-secondary hover:bg-surface-sunken hover:text-text-primary",
                )
              }
            >
              {({ isActive }) => (
                <>
                  <span
                    className={clsx(
                      "absolute -left-[9px] h-4.5 w-0.5 rounded-r bg-brand-500 transition-opacity duration-150",
                      isActive ? "opacity-100" : "opacity-0",
                    )}
                    aria-hidden
                  />
                  <ChildIcon className="size-3.5" aria-hidden />
                  {label}
                </>
              )}
            </NavLink>
            </Fragment>
          ))}
        </div>
      )}
    </div>
  );
}

// The tenant app's own rail — light surface-raised against the app's
// surface canvas, brand-500 accent, deliberately the opposite register from
// the Platform Console's dark ink-900 sidebar. Structure (logo mark, nav
// list, active-item accent bar, account footer) mirrors the platform
// sidebar exactly.
export function Sidebar() {
  const navigate = useNavigate();
  const { user, logout } = useAuth();

  const orgQuery = useQuery({ queryKey: ["organization", "self"], queryFn: getOrganizationSelf });
  const org = orgQuery.data;

  const navItems: NavItem[] = [
    { to: "/app", label: "Dashboard", icon: Gauge, end: true },
    { to: "/app/reception", label: "Reception", icon: UserPlus, end: false },
    { to: "/app/patients", label: "Patients", icon: UserRound, end: false },
    {
      to: "/app/registration",
      label: "Patient Registration",
      icon: UserPlus,
      end: false,
      children: [
        { to: "/app/registration/new-patient", label: "Add New Patient", icon: UserRoundPlus },
        { to: "/app/registration/offline-new-patient", label: "Offline registration", icon: UserRoundPlus },
        { to: "/app/registration/new-visit", label: "Add New Visit", icon: ClipboardPlus },
        { to: "/app/registration/visits", label: "Patients' Visits", icon: ClipboardList },
      ],
    },
    {
      to: "/app/reception",
      label: "Reception",
      icon: Ticket,
      end: false,
      children: [
        { to: "/app/reception/manual-token", label: "Manual token", icon: TicketPlus },
        { to: "/app/reception/queue", label: "Queue management", icon: ListOrdered },
      ],
    },
    {
      to: "/app/clinical",
      label: "Clinical Services",
      icon: Stethoscope,
      end: false,
      children: [
        { to: "/app/clinical/vitals", label: "Vitals", icon: HeartPulse },
        { to: "/app/clinical/patient-care", label: "Patient Care", icon: NotebookPen },
        // ICD-10 conditions, Link medicine and Allergies, kept by doctors and pharmacists.
        ...(user?.role && REFERENCE_VIEW_ROLES.has(user.role)
          ? [{ to: "/app/clinical/medicines-allergies", label: "Medicines & allergies", icon: BookOpenCheck }]
          : []),
      ],
    },
    ...(user?.role && APPOINTMENT_ROLES.has(user.role)
      ? [{ to: "/app/appointments", label: "Appointments", icon: CalendarDays, end: false }]
      : []),
    { to: "/app/notifications", label: "Notifications", icon: Bell, end: false },
    { to: "/app/referrals", label: "Referrals", icon: GitPullRequest, end: false },
    { to: "/app/sync", label: "Offline sync", icon: RefreshCw, end: false },
    {
      to: "/app/pharmacy",
      label: "Pharmacy",
      icon: Pill,
      end: false,
      children: [
        { to: "/app/pharmacy", label: "Pharmacy home", icon: LayoutDashboard, end: true },
        { to: "/app/pharmacy/dispensing", label: "Dispensing", icon: Pill },
        { to: "/app/pharmacy/catalogue", label: "Product Catalogue", icon: BookOpenText, end: true },
        { to: "/app/pharmacy/catalogue/new", label: "Add product", icon: PackagePlus },
        { to: "/app/pharmacy/demanders", label: "Demanders", icon: Building2, group: "Distributors" },
        { to: "/app/pharmacy/suppliers", label: "Suppliers", icon: Truck, group: "Distributors" },
        { to: "/app/pharmacy/receive-orders", label: "Receive orders", icon: PackageCheck, group: "Ordering & Receiving" },
        { to: "/app/pharmacy/purchase-orders", label: "Purchase orders", icon: ReceiptText, group: "Ordering & Receiving" },
        { to: "/app/pharmacy/requisitions", label: "Requisitions", icon: ClipboardList, group: "Ordering & Receiving" },
      ],
    },
    ...(user?.role === "ORG_ADMIN" ? [{ to: "/app/staff", label: "Staff", icon: UsersIcon, end: false }] : []),
    { to: "/app/settings", label: "Settings", icon: Settings, end: false },
    ...(user?.role === "ORG_ADMIN"
      ? [{ to: "/app/audit", label: "Audit trail", icon: ClipboardList, end: false }]
      : []),
  ];

  // navigate() before logout(), deliberately — RequireAuth's own redirect
  // reads getTenantSlug() too, and clearTenantAuth() (inside logout())
  // erases it. Navigating first moves the matched route off /app before
  // user ever goes null, so RequireAuth's redirect never has a reason to
  // fire during a sign-out click at all.
  const handleSignOut = () => {
    const slug = getTenantSlug();
    navigate(slug ? `/org/${slug}/login` : "/login", { replace: true });
    logout();
  };

  return (
    <aside className="sticky top-0 hidden h-screen w-64 shrink-0 flex-col border-r border-border-subtle bg-surface-raised lg:flex">
      <div className="flex items-center gap-2.5 px-5 pb-2 pt-6">
        {org?.logoUrl ? (
          <img src={org.logoUrl} alt="" className="size-8 shrink-0 rounded-md object-cover" />
        ) : (
          <span className="flex size-8 shrink-0 items-center justify-center rounded-md bg-brand-500 text-[13px] font-bold text-white">
            {org?.shortName?.charAt(0) ?? org?.displayName?.charAt(0) ?? "U"}
          </span>
        )}
        <div className="min-w-0 leading-tight">
          <p className="truncate text-[13.5px] font-semibold text-text-primary">
            {org?.displayName ?? "Loading…"}
          </p>
          <p className="text-[11px] font-medium uppercase tracking-wider text-text-secondary">
            {org?.shortName ?? " "}
          </p>
        </div>
      </div>

      <nav className="mt-6 flex flex-1 flex-col gap-0.5 px-3">
        {navItems.map((item) => {
          const { to, label, icon: Icon, end, children } = item;
          if (children) return <NavSection key={to} item={{ ...item, children }} />;
          return (
          <NavLink
            key={to}
            to={to}
            end={end}
            className={({ isActive }) =>
              clsx(
                NAV_LINK_CLASSES,
                isActive
                  ? "bg-brand-50 text-brand-700"
                  : "text-text-secondary hover:bg-surface-sunken hover:text-text-primary",
              )
            }
          >
            {({ isActive }) => (
              <>
                <span
                  className={clsx(
                    "absolute -left-3 h-4.5 w-0.5 rounded-r bg-brand-500 transition-opacity duration-150",
                    isActive ? "opacity-100" : "opacity-0",
                  )}
                  aria-hidden
                />
                <Icon className="size-4" aria-hidden />
                {label}
              </>
            )}
          </NavLink>
          );
        })}
      </nav>

      {user && (
        <div className="border-t border-border-subtle p-3">
          <div className="flex items-center gap-2.5 rounded-md px-2 py-2">
            <span className="flex size-8 shrink-0 items-center justify-center rounded-full border border-brand-500/30 bg-brand-50 text-[11.5px] font-semibold text-brand-700">
              {initials(user.firstName, user.lastName)}
            </span>
            <div className="min-w-0 leading-tight">
              <p className="truncate text-[13px] font-semibold text-text-primary">
                {user.firstName} {user.lastName}
              </p>
              <p className="truncate text-[12px] text-text-secondary">{user.email}</p>
            </div>
          </div>
          <button
            type="button"
            onClick={handleSignOut}
            className="mt-1 flex w-full items-center gap-2.5 rounded-md px-2 py-2 text-[13px] font-medium text-text-secondary transition-colors duration-150 hover:bg-surface-sunken hover:text-text-primary"
          >
            <LogOut className="size-4" aria-hidden />
            Sign out
          </button>
        </div>
      )}
    </aside>
  );
}
