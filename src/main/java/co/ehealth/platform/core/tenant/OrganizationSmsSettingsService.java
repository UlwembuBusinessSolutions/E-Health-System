package co.ehealth.platform.core.tenant;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.common.SecretEncryptor;
import co.ehealth.platform.core.security.CurrentStaff;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;

@Service
public class OrganizationSmsSettingsService {
    private final OrganizationRepository organizations;
    private final SecretEncryptor encryptor;
    private final AuditLogService audit;

    public OrganizationSmsSettingsService(OrganizationRepository organizations, SecretEncryptor encryptor,
                                          AuditLogService audit) {
        this.organizations = organizations;
        this.encryptor = encryptor;
        this.audit = audit;
    }

    public OrganizationSmsSettings getOwnSettings() {
        return ownOrganization().getSmsSettings();
    }

    @Transactional
    public OrganizationSmsSettings updateOwnSettings(boolean enabled, String clientId, String clientSecret) {
        Organization organization = ownOrganization();
        OrganizationSmsSettings previous = organization.getSmsSettings();
        String normalizedId = clientId == null || clientId.isBlank() ? null : clientId.trim();
        boolean secretChanged = clientSecret != null && !clientSecret.isBlank();
        if (!Objects.equals(normalizedId, previous.clientId()) && previous.hasSecret() && !secretChanged) {
            throw new InvalidSmsSettingsException("Enter the matching client secret when changing the Client ID.");
        }
        String encryptedSecret = secretChanged ? encryptor.encrypt(clientSecret.trim()) : previous.encryptedClientSecret();
        OrganizationSmsSettings updated = new OrganizationSmsSettings(enabled, normalizedId, encryptedSecret);
        if (enabled && !updated.isUsable()) {
            throw new InvalidSmsSettingsException("Enter a Client ID and Client Secret before enabling SMS.");
        }
        organization.setSmsSettings(updated);
        organizations.save(organization);
        audit.append(CurrentStaff.userId(), null, "ORGANIZATION_SMS_SETTINGS_UPDATED", "Organization",
                organization.getId().toString(), AuditDetails.of("enabled", previous.enabled()),
                AuditDetails.of("enabled", enabled, "secretChanged", secretChanged));
        return updated;
    }

    // Resolve only the current tenant's credentials; never fall back to another organization.
    public Optional<Credentials> resolveForCurrentTenant() {
        String tenant = TenantContext.getCurrentTenant();
        if (tenant == null) return Optional.empty();
        return organizations.findBySchemaName(tenant)
                .map(Organization::getSmsSettings)
                .filter(OrganizationSmsSettings::isUsable)
                .map(settings -> new Credentials(settings.clientId(), encryptor.decrypt(settings.encryptedClientSecret())));
    }

    private Organization ownOrganization() {
        String tenant = TenantContext.getCurrentTenant();
        if (tenant == null) throw new IllegalStateException("No organization selected");
        return organizations.findBySchemaName(tenant)
                .orElseThrow(() -> new IllegalStateException("Unknown organization for current tenant"));
    }

    public record Credentials(String clientId, String clientSecret) {
        @Override
        public String toString() {
            return "SmsFlowCredentials[redacted]";
        }
    }
}
