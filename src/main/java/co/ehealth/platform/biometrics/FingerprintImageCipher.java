package co.ehealth.platform.biometrics;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

// AES-256-GCM over fingerprint image bytes, applied before anything leaves this
// server, so a copy of the bucket (or a leaked presigned link, which this
// feature never issues anyway) is unreadable without app.biometrics.encryption-key.
// Same construction as core/common/SecretEncryptor, but for bytes rather than
// strings and with its own key (application.yml's why-note on why).
//
// Layout: [version byte][12-byte IV][ciphertext + 16-byte tag]. The version byte
// leaves room to rotate keys later without guessing which key wrote a blob.
// The S3 key is bound in as associated data, so a blob copied under another
// fingerprint's key fails to decrypt instead of quietly showing the wrong finger.
@Component
public class FingerprintImageCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final byte FORMAT_VERSION = 1;
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public FingerprintImageCipher(@Value("${app.biometrics.encryption-key}") String base64Key) {
        byte[] raw = Base64.getDecoder().decode(base64Key);
        if (raw.length != 32) {
            throw new IllegalStateException("app.biometrics.encryption-key must be 32 bytes, base64-encoded");
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    public byte[] encrypt(byte[] plaintext, String associatedData) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            byte[] ciphertext = cipher.doFinal(plaintext);
            byte[] out = new byte[1 + IV_LENGTH + ciphertext.length];
            out[0] = FORMAT_VERSION;
            System.arraycopy(iv, 0, out, 1, IV_LENGTH);
            System.arraycopy(ciphertext, 0, out, 1 + IV_LENGTH, ciphertext.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to encrypt fingerprint image", e);
        }
    }

    public byte[] decrypt(byte[] blob, String associatedData) {
        if (blob.length < 1 + IV_LENGTH || blob[0] != FORMAT_VERSION) {
            throw new IllegalStateException("Unrecognised fingerprint image format");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, blob, 1, IV_LENGTH));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(blob, 1 + IV_LENGTH, blob.length - 1 - IV_LENGTH);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to decrypt fingerprint image", e);
        }
    }
}
