import { useEffect, type ReactNode } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter, useLocation } from "react-router-dom";
import { AuthProvider } from "@/auth/AuthContext";
import { PlatformAuthProvider } from "@/platform/PlatformAuthContext";
import { PatientAuthProvider } from "@/patient-portal/PatientAuthContext";
import { ToastProvider } from "@/shared/components/toast/ToastProvider";

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
});

export function AppProviders({ children }: { children: ReactNode }) {
  return (
    <BrowserRouter>
      <ScrollToTopOnRouteChange />
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <PlatformAuthProvider>
            <PatientAuthProvider>
              <ToastProvider>
                {children}
              </ToastProvider>
            </PatientAuthProvider>
          </PlatformAuthProvider>
        </AuthProvider>
      </QueryClientProvider>
    </BrowserRouter>
  );
}

// Auth redirects can take someone from a long, scrolled app page back to the
// top-level sign-in route. Reset the viewport on navigation so the new page
// doesn't open at the old route's scroll offset (which can leave login blank).
function ScrollToTopOnRouteChange() {
  const { pathname } = useLocation();
  useEffect(() => {
    window.scrollTo(0, 0);
  }, [pathname]);
  return null;
}
