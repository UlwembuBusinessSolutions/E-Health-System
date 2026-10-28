package com.company.fingerprint.web;

import com.company.fingerprint.domain.Finger;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** JSON request/response bodies. "image" is the base64 PNG exactly as the scanner agent sent it. */
public final class ApiDtos {

    private ApiDtos() {}

    private static final int MAX_IMAGE_BASE64 = 2_000_000; // ~1.5 MB image, far above any real scan

    public record EnrollRequest(
            @NotBlank @Size(max = 64) String userId,
            @NotNull Finger finger,
            @NotBlank @Size(max = MAX_IMAGE_BASE64) String image,
            @Min(250) @Max(1000) int dpi,
            @Min(0) @Max(100) int quality,
            @Size(max = 64) String stationId) {}

    public record VerifyRequest(
            @NotBlank @Size(max = 64) String userId,
            @NotBlank @Size(max = MAX_IMAGE_BASE64) String image,
            @Min(250) @Max(1000) int dpi,
            @Size(max = 64) String stationId) {}

    public record IdentifyRequest(
            @NotBlank @Size(max = MAX_IMAGE_BASE64) String image,
            @Min(250) @Max(1000) int dpi,
            @Size(max = 64) String stationId) {}

    public record EnrollResponse(long fingerprintId, String userId, Finger finger) {}

    public record VerifyResponse(boolean match, double score, Finger matchedFinger) {}

    public record IdentifyResponse(boolean match, String userId, Finger finger, double score) {}

    public record FingerprintSummary(long id, Finger finger, int quality, String stationId,
                                     String enrolledBy, Instant createdAt) {}

    public record ErrorResponse(String code, String message) {}
}
