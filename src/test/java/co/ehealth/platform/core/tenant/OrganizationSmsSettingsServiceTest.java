package co.ehealth.platform.core.tenant;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.common.SecretEncryptor;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrganizationSmsSettingsServiceTest {
    private final OrganizationRepository organizations = mock(OrganizationRepository.class);
    private final SecretEncryptor encryptor = new SecretEncryptor(Base64.getEncoder().encodeToString(new byte[32]));
    private final AuditLogService audit = mock(AuditLogService.class);
    private final OrganizationSmsSettingsService service = new OrganizationSmsSettingsService(organizations, encryptor, audit);
    private Organization organization;

    @BeforeEach
    void setUp() {
        organization = new Organization("clinic", "tenant_clinic", "Clinic", OrganizationSector.PUBLIC, "CLN");
        ReflectionTestUtils.setField(organization, "id", UUID.randomUUID());
        TenantContext.setCurrentTenant("tenant_clinic");
        when(organizations.findBySchemaName("tenant_clinic")).thenReturn(Optional.of(organization));
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void savesEncryptedSecretAndOnlyExposesPresenceInSettingsResponse() throws Exception {
        var updated = service.updateOwnSettings(true, " client-one ", "secret-one");
        assertEquals("client-one", updated.clientId());
        assertNotEquals("secret-one", updated.encryptedClientSecret());
        assertEquals("secret-one", encryptor.decrypt(updated.encryptedClientSecret()));
        var response = new OrganizationSmsSettingsController(service).get();
        String json = new ObjectMapper().writeValueAsString(response);
        assertTrue(response.clientSecretSet());
        assertTrue(response.usable());
        assertFalse(json.contains("secret-one"));
        assertFalse(json.contains("encryptedClientSecret"));
        assertFalse(json.contains(updated.encryptedClientSecret()));
        verify(audit).append(isNull(), isNull(), eq("ORGANIZATION_SMS_SETTINGS_UPDATED"), eq("Organization"), anyString(),
                eq("{\"enabled\":false}"), eq("{\"enabled\":true,\"secretChanged\":true}"));
    }

    @Test
    void blankSecretPreservesExistingSecretAndCanDisableSending() {
        var original = service.updateOwnSettings(true, "client-one", "secret-one");
        var disabled = service.updateOwnSettings(false, "client-one", " ");
        assertEquals(original.encryptedClientSecret(), disabled.encryptedClientSecret());
        assertTrue(service.resolveForCurrentTenant().isEmpty());
        service.updateOwnSettings(true, "client-one", null);
        assertEquals("secret-one", service.resolveForCurrentTenant().orElseThrow().clientSecret());
    }

    @Test
    void enablingRequiresBothCredentials() {
        assertThrows(InvalidSmsSettingsException.class, () -> service.updateOwnSettings(true, "client-one", null));
        assertThrows(InvalidSmsSettingsException.class, () -> service.updateOwnSettings(true, " ", "secret-one"));
        verify(organizations, never()).save(any());
    }

    @Test
    void changingTheClientIdRequiresItsMatchingSecret() {
        service.updateOwnSettings(true, "client-one", "secret-one");
        assertThrows(InvalidSmsSettingsException.class, () -> service.updateOwnSettings(true, "client-two", ""));
        assertEquals("client-one", service.getOwnSettings().clientId());
        service.updateOwnSettings(true, "client-two", "secret-two");
        assertEquals("secret-two", service.resolveForCurrentTenant().orElseThrow().clientSecret());
    }

    @Test
    void credentialsNeverCrossTenantBoundaries() {
        service.updateOwnSettings(true, "client-one", "secret-one");
        var other = new Organization("other", "tenant_other", "Other", OrganizationSector.PUBLIC, "OTH");
        other.setSmsSettings(new OrganizationSmsSettings(true, "client-two", encryptor.encrypt("secret-two")));
        when(organizations.findBySchemaName("tenant_other")).thenReturn(Optional.of(other));
        assertEquals("client-one", service.resolveForCurrentTenant().orElseThrow().clientId());
        TenantContext.setCurrentTenant("tenant_other");
        assertEquals("secret-two", service.resolveForCurrentTenant().orElseThrow().clientSecret());
        TenantContext.setCurrentTenant("unknown");
        assertTrue(service.resolveForCurrentTenant().isEmpty());
        TenantContext.clear();
        assertTrue(service.resolveForCurrentTenant().isEmpty());
    }

    @Test
    void migrationDefaultDeserializesAsDisabledAndRoundTripsOnlyStoredFields() throws Exception {
        var mapper = new ObjectMapper();
        var defaults = mapper.readValue("{}", OrganizationSmsSettings.class);
        assertFalse(defaults.enabled());
        assertFalse(defaults.isUsable());
        var settings = service.updateOwnSettings(true, "client-one", "secret-one");
        String json = mapper.writeValueAsString(settings);
        assertFalse(json.contains("usable"));
        assertEquals(settings, mapper.readValue(json, OrganizationSmsSettings.class));
    }
}
