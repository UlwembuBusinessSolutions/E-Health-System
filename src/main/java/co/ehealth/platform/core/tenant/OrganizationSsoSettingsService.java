package co.ehealth.platform.core.tenant;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.security.CurrentStaff;

import co.ehealth.platform.core.common.SecretEncryptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// The tenant-self-service read/write half of OrganizationSsoSettings —
// same "resolve the caller's own org from TenantContext" shape as
// OrganizationMailSettingsService. Write access is enforced by
// OrganizationSsoSettingsController living under /api/v1/admin/** ->
// ORG_ADMIN (SecurityConfig), not by anything in this class.
@Service
public class OrganizationSsoSettingsService {

    private final OrganizationRepository organizationRepository;
    private final SecretEncryptor secretEncryptor;

    private final AuditLogService auditLogService;

    public OrganizationSsoSettingsService(OrganizationRepository organizationRepository,
                                           SecretEncryptor secretEncryptor, AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
        this.organizationRepository = organizationRepository;
        this.secretEncryptor = secretEncryptor;
    }

    public OrganizationSsoSettings getOwnSsoSettings() {
        return getOwnOrganization().getSsoSettings();
    }

    // A blank client secret means "leave the stored one alone" — same
    // reasoning as OrganizationMailSettingsService.applyUpdate()'s own
    // why-note on the mail password: the GET side never returns the
    // decrypted secret, so the edit form has no way to round-trip it and
    // always submits it blank unless someone is actually typing a new one.
    @Transactional
    public OrganizationSsoSettings updateOwnSsoSettings(boolean enabled, String microsoftTenantId, String clientId,
                                                          String rawClientSecret) {
        Organization organization = getOwnOrganization();
        String encryptedClientSecret = (rawClientSecret == null || rawClientSecret.isBlank())
                ? organization.getSsoSettings().encryptedClientSecret()
                : secretEncryptor.encrypt(rawClientSecret);
        OrganizationSsoSettings updated = new OrganizationSsoSettings(
                enabled, blankToNull(microsoftTenantId), blankToNull(clientId), encryptedClientSecret);
        boolean wasEnabled = organization.getSsoSettings().enabled();
        organization.setSsoSettings(updated);
        organizationRepository.save(organization);
        auditLogService.append(CurrentStaff.userId(), null, "ORGANIZATION_SSO_SETTINGS_UPDATED", "Organization",
                organization.getId().toString(), AuditDetails.of("enabled", wasEnabled),
                AuditDetails.of("enabled", enabled, "microsoftTenantId", blankToNull(microsoftTenantId),
                        "clientId", blankToNull(clientId), "secretChanged", rawClientSecret != null && !rawClientSecret.isBlank()));
        return updated;
    }

    private Organization getOwnOrganization() {
        String schemaName = TenantContext.getCurrentTenant();
        return organizationRepository.findBySchemaName(schemaName)
                .orElseThrow(() -> new IllegalStateException("Unknown organization for current tenant"));
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }
}
