package co.ehealth.platform.core.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

// The signed-in staff member of the current request, for the audit trail of
// actions whose service methods aren't handed the user (a document opened, a
// setting saved). Null outside a staff request (patient portal, platform
// console, background jobs), which the audit log accepts.
public final class CurrentStaff {

    private CurrentStaff() {
    }

    public static UUID userId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof AuthenticatedPrincipal principal
                ? principal.userId() : null;
    }
}
