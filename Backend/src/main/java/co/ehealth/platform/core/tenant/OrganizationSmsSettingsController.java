package co.ehealth.platform.core.tenant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

// SecurityConfig restricts /api/v1/admin/** to ORG_ADMIN.
@RestController
public class OrganizationSmsSettingsController {
    private final OrganizationSmsSettingsService settings;

    public OrganizationSmsSettingsController(OrganizationSmsSettingsService settings) {
        this.settings = settings;
    }

    @GetMapping("/api/v1/admin/organization/sms-settings")
    public SmsSettingsResponse get() {
        return SmsSettingsResponse.from(settings.getOwnSettings());
    }

    @PatchMapping("/api/v1/admin/organization/sms-settings")
    public SmsSettingsResponse update(@Valid @RequestBody SmsSettingsRequest request) {
        return SmsSettingsResponse.from(settings.updateOwnSettings(request.enabled(), request.clientId(), request.clientSecret()));
    }

    public record SmsSettingsRequest(@NotNull Boolean enabled, @Size(max = 200) String clientId,
                                     @Size(max = 500) String clientSecret) {
        @Override
        public String toString() {
            return "SmsSettingsRequest[enabled=" + enabled + ", credentials=redacted]";
        }
    }

    public record SmsSettingsResponse(boolean enabled, String clientId, boolean clientSecretSet, boolean usable) {
        static SmsSettingsResponse from(OrganizationSmsSettings settings) {
            return new SmsSettingsResponse(settings.enabled(), settings.clientId(), settings.hasSecret(), settings.isUsable());
        }
    }
}
