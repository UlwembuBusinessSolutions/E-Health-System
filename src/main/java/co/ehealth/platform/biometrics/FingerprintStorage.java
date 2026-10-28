package co.ehealth.platform.biometrics;

import co.ehealth.platform.core.tenant.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

import java.util.UUID;

// Same bucket and credentials as every other upload (core/storage/StorageConfig),
// under its own fingerprints/ prefix. Unlike patient documents there is no
// presigned-link path at all: images go up encrypted by FingerprintImageCipher
// and only ever come back through the backend, decrypted for a signed-in user
// with the right permission. The object key is random, so nothing in the
// bucket says whose finger it is; S3 server-side encryption sits underneath
// the app's own.
@Component
public class FingerprintStorage {

    private final S3Client s3Client;
    private final FingerprintImageCipher cipher;
    private final String bucketName;

    public FingerprintStorage(S3Client s3Client, FingerprintImageCipher cipher,
                              @Value("${app.storage.bucket-name}") String bucketName) {
        this.s3Client = s3Client;
        this.cipher = cipher;
        this.bucketName = bucketName;
    }

    public String put(byte[] png) {
        String key = "fingerprints/%s/%s".formatted(TenantContext.getCurrentTenant(), UUID.randomUUID());
        byte[] encrypted = cipher.encrypt(png, key);
        s3Client.putObject(
                PutObjectRequest.builder().bucket(bucketName).key(key)
                        .contentType("application/octet-stream")
                        .serverSideEncryption(ServerSideEncryption.AES256)
                        .build(),
                RequestBody.fromBytes(encrypted));
        return key;
    }

    public byte[] get(String key) {
        byte[] encrypted = s3Client.getObjectAsBytes(
                GetObjectRequest.builder().bucket(bucketName).key(key).build()).asByteArray();
        return cipher.decrypt(encrypted, key);
    }
}
