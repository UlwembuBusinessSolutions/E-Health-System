package com.company.fingerprint.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Settings under "fingerprint:" in application.yml.
 *
 * @param storage            "s3" in production, "local" for development without AWS
 * @param s3                 S3 bucket settings
 * @param localStoragePath   folder used when storage = local
 * @param cacheDir           local disk cache of (encrypted) templates, so reception keeps
 *                           working if the internet / S3 is unreachable
 * @param encryptionKey      base64 AES-256 key used to encrypt templates before they leave the server
 * @param matchThreshold     SourceAFIS score needed to count as a match (40 is the library's recommended default)
 * @param minQuality         reject enrollments with a scanner quality score below this
 * @param duplicateCheck     on enroll, refuse a finger that already matches another enrolled person
 * @param storeRawImage      also keep the encrypted original image in S3 (lets you re-extract templates
 *                           if you change matching engine later; more sensitive data to protect)
 * @param corsAllowedOrigins only needed if React is served from a different address than this backend
 */
@ConfigurationProperties(prefix = "fingerprint")
public record FingerprintProperties(
        String storage,
        S3 s3,
        String localStoragePath,
        String cacheDir,
        String encryptionKey,
        double matchThreshold,
        int minQuality,
        boolean duplicateCheck,
        boolean storeRawImage,
        List<String> corsAllowedOrigins
) {
    /**
     * @param bucket   e.g. company-fingerprints
     * @param region   af-south-1 (Cape Town) keeps the data in South Africa
     * @param kmsKeyId optional KMS key ARN/alias for server-side encryption; blank = bucket default
     * @param prefix   folder inside the bucket, e.g. fingerprints
     */
    public record S3(String bucket, String region, String kmsKeyId, String prefix) {}
}
