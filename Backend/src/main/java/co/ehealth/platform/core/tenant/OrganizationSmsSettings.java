package co.ehealth.platform.core.tenant;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OrganizationSmsSettings(boolean enabled, String clientId, String encryptedClientSecret) {
    public static OrganizationSmsSettings empty() {
        return new OrganizationSmsSettings(false, null, null);
    }

    @JsonIgnore
    public boolean isUsable() {
        return enabled && clientId != null && !clientId.isBlank() && hasSecret();
    }

    public boolean hasSecret() {
        return encryptedClientSecret != null && !encryptedClientSecret.isBlank();
    }

    @Override
    public String toString() {
        return "OrganizationSmsSettings[enabled=" + enabled + ", clientSecretSet=" + hasSecret() + "]";
    }
}
