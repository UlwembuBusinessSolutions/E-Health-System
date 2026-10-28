package com.company.fingerprint.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteMarkerEntry;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsRequest;
import software.amazon.awssdk.services.s3.model.ListObjectVersionsResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.ObjectVersion;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/**
 * Stores encrypted templates in a private S3 bucket with SSE-KMS encryption at rest.
 * React never talks to S3; only this backend does, using its own IAM credentials.
 */
public class S3TemplateStorage implements TemplateStorage {

    private static final Logger log = LoggerFactory.getLogger(S3TemplateStorage.class);

    private final S3Client s3;
    private final String bucket;
    private final String kmsKeyId;

    public S3TemplateStorage(S3Client s3, String bucket, String kmsKeyId) {
        this.s3 = s3;
        this.bucket = bucket;
        this.kmsKeyId = (kmsKeyId == null || kmsKeyId.isBlank()) ? null : kmsKeyId;
    }

    @Override
    public void put(String key, byte[] data) {
        PutObjectRequest.Builder req = PutObjectRequest.builder()
                .bucket(bucket)
                .key(key)
                .contentType("application/octet-stream")
                .serverSideEncryption(ServerSideEncryption.AWS_KMS);
        if (kmsKeyId != null) req.ssekmsKeyId(kmsKeyId);
        try {
            s3.putObject(req.build(), RequestBody.fromBytes(data));
        } catch (SdkClientException e) {
            throw new StorageUnavailableException("Cannot reach S3 to upload " + key, e);
        }
    }

    @Override
    public byte[] get(String key) {
        try {
            return s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build()).asByteArray();
        } catch (NoSuchKeyException e) {
            throw new StorageNotFoundException(key);
        } catch (SdkClientException e) {
            throw new StorageUnavailableException("Cannot reach S3 to download " + key, e);
        }
    }

    /**
     * Deletes every version and delete-marker of the key. With bucket versioning on,
     * a plain delete would only hide the object, and POPIA deletion must be real.
     */
    @Override
    public void delete(String key) {
        try {
            ListObjectVersionsRequest list = ListObjectVersionsRequest.builder().bucket(bucket).prefix(key).build();
            for (ListObjectVersionsResponse page : s3.listObjectVersionsPaginator(list)) {
                for (ObjectVersion v : page.versions()) {
                    if (v.key().equals(key)) deleteVersion(key, v.versionId());
                }
                for (DeleteMarkerEntry m : page.deleteMarkers()) {
                    if (m.key().equals(key)) deleteVersion(key, m.versionId());
                }
            }
        } catch (SdkClientException e) {
            throw new StorageUnavailableException("Cannot reach S3 to delete " + key, e);
        } catch (S3Exception e) {
            log.error("S3 refused delete of {}: {}", key, e.awsErrorDetails().errorMessage());
            throw e;
        }
    }

    private void deleteVersion(String key, String versionId) {
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).versionId(versionId).build());
    }
}
