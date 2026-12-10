import { Navigate, Outlet, useLocation } from "react-router-dom";
import { useAuth } from "@/auth/AuthContext";
import { Sidebar } from "./components/Sidebar";
import { MobileTopBar } from "./components/MobileTopBar";
import { useOrganizationBranding } from "./useOrganizationBranding";

// The authenticated frame every real tenant screen renders inside —
// Dashboard, Staff, and staff creation. Mirrors PlatformShell.tsx exactly
// (same layout, different sidebar palette) so the two products share one
// shell shape. Wraps only the RequireAuth subtree in router.tsx — a
// signed-out visitor has no session or nav destinations to show yet.
export function AppShell() {
  useOrganizationBranding();
  const { user } = useAuth();
  const location = useLocation();
  const queueMarshal = user?.role === "Queue Marshall";
  const queueMarshalPaths = ["/app", "/app/reception/queue", "/app/reception/manual-token"];
  const allowedForMarshal = queueMarshalPaths.includes(location.pathname);

  if (queueMarshal && !allowedForMarshal) {
    return <Navigate to="/app/reception/queue" replace />;
  }
  if (queueMarshal && location.pathname === "/app") {
    return <Navigate to="/app/reception/queue" replace />;
  }

  return (
    <div className="flex min-h-screen flex-col lg:flex-row">
      <Sidebar />
      <MobileTopBar />
      <main className="min-w-0 flex-1">
        <div className="mx-auto w-full max-w-6xl px-4 py-8 sm:px-8 sm:py-10">
        <Outlet />
        </div>
      </main>
    </div>
  );
}
