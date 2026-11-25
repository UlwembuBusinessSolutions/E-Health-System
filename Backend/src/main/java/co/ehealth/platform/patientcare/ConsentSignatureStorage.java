package co.ehealth.platform.patientcare;

import co.ehealth.platform.core.tenant.TenantContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.util.UUID;

// Keeps the two signatures of a consent form (PNG images drawn on the
// signature pad) in the same object storage as patient documents. The key
// holds the tenant and the form, so a signature is only ever read back
// through the form it was signed on.
@Component
public class ConsentSignatureStorage {

    // Who signed: the client (patient or guardian) or the health worker.
    public enum Party { CLIENT, HEALTH_WORKER }

    static final int MAX_BYTES = 512 * 1024;
    private static final int[] PNG_MAGIC = {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private final S3Client s3Client;
    private final String bucketName;

    public ConsentSignatureStorage(S3Client s3Client, @Value("${app.storage.bucket-name}") String bucketName) {
        this.s3Client = s3Client;
        this.bucketName = bucketName;
    }

    // A drawn signature as the pad sends it: a PNG, not empty, not huge.
    static boolean isSignatureImage(byte[] png) {
        if (png == null || png.length <= PNG_MAGIC.length || png.length > MAX_BYTES) {
            return false;
        }
        for (int i = 0; i < PNG_MAGIC.length; i++) {
            if ((png[i] & 0xFF) != PNG_MAGIC[i]) {
                return false;
            }
        }
        return true;
    }

    public void store(UUID consentFormId, Party party, byte[] png) {
        s3Client.putObject(PutObjectRequest.builder().bucket(bucketName).key(keyOf(consentFormId, party))
                .contentType("image/png").build(), RequestBody.fromBytes(png));
    }

    public byte[] load(UUID consentFormId, Party party) {
        try {
            return s3Client.getObjectAsBytes(GetObjectRequest.builder().bucket(bucketName)
                    .key(keyOf(consentFormId, party)).build()).asByteArray();
        } catch (NoSuchKeyException missing) {
            throw new ConsentFormNotFoundException();
        }
    }

    private String keyOf(UUID consentFormId, Party party) {
        return "patient-care/%s/consent-forms/%s/%s.png".formatted(TenantContext.getCurrentTenant(), consentFormId,
                party == Party.CLIENT ? "client" : "health-worker");
    }
}
