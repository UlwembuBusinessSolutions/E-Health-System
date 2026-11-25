package co.ehealth.platform.core.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import co.ehealth.platform.core.audit.AuditLogService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

class OrganizationBrandingServiceTest {

    private static final String BASE_URL = "https://bucket.example";

    private final S3Client s3 = mock(S3Client.class);
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-11-24T07:20:45Z"));
    private final Clock clock = new Clock() {
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    };
    private final OrganizationBrandingService service = new OrganizationBrandingService(
            mock(OrganizationRepository.class), s3, "bucket", BASE_URL, mock(AuditLogService.class), clock);
    private final Organization tshwane = new Organization("tshwane", "tshwane", "City of Tshwane", OrganizationSector.PUBLIC, "TSH");

    @Test
    void replacingALogoGivesANewUrlSoBrowsersShowTheNewImage() {
        String first = service.uploadLogoForOrganization(tshwane, png("first"));
        now.set(now.get().plusSeconds(47));
        String second = service.uploadLogoForOrganization(tshwane, png("second"));

        assertThat(first).isEqualTo(BASE_URL + "/org-logos/tshwane.png?v=" + Instant.parse("2026-11-24T07:20:45Z").toEpochMilli());
        assertThat(second).isNotEqualTo(first).startsWith(BASE_URL + "/org-logos/tshwane.png?v=");
        assertThat(tshwane.getBranding().logoUrl()).isEqualTo(second);
    }

    @Test
    void aReplacedLogoOverwritesTheSameStoredFile() {
        service.uploadLogoForOrganization(tshwane, png("first"));
        now.set(now.get().plusSeconds(1));
        service.uploadLogoForOrganization(tshwane, png("second"));

        ArgumentCaptor<PutObjectRequest> puts = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3, times(2)).putObject(puts.capture(), any(RequestBody.class));
        List<String> keys = puts.getAllValues().stream().map(PutObjectRequest::key).toList();
        assertThat(keys).containsExactly("org-logos/tshwane.png", "org-logos/tshwane.png");
    }

    private static MockMultipartFile png(String content) {
        return new MockMultipartFile("file", "logo.png", "image/png", content.getBytes());
    }
}
