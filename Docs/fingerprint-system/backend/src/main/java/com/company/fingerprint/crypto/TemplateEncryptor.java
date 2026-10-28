package com.company.fingerprint.crypto;

import com.company.fingerprint.config.FingerprintProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM encryption of templates BEFORE they are written to S3 or the disk cache.
 * S3's own encryption (SSE-KMS) is a second layer on top of this.
 *
 * Stored format: [1 byte version][12 byte IV][ciphertext + 16 byte auth tag]
 *
 * Keep the key out of source control: pass it as the FINGERPRINT_ENCRYPTION_KEY
 * environment variable or load it from AWS Secrets Manager. Generate one with:
 *     openssl rand -base64 32
 * Losing this key means losing every enrolled fingerprint, so back it up securely.
 */
@Component
public class TemplateEncryptor {

    private static final byte VERSION = 1;
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public TemplateEncryptor(FingerprintProperties props) {
        if (props.encryptionKey() == null || props.encryptionKey().isBlank()) {
            throw new IllegalStateException("fingerprint.encryption-key is not set (FINGERPRINT_ENCRYPTION_KEY)");
        }
        byte[] raw = Base64.getDecoder().decode(props.encryptionKey());
        if (raw.length != 32) {
            throw new IllegalStateException("fingerprint.encryption-key must be 32 bytes (base64), got " + raw.length);
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    public byte[] encrypt(byte[] plain) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain);
            return ByteBuffer.allocate(1 + IV_LENGTH + encrypted.length)
                    .put(VERSION).put(iv).put(encrypted).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    public byte[] decrypt(byte[] stored) {
        try {
            ByteBuffer buf = ByteBuffer.wrap(stored);
            byte version = buf.get();
            if (version != VERSION) throw new IllegalStateException("Unknown template format version " + version);
            byte[] iv = new byte[IV_LENGTH];
            buf.get(iv);
            byte[] encrypted = new byte[buf.remaining()];
            buf.get(encrypted);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return cipher.doFinal(encrypted);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Decryption failed (wrong key or corrupted data)", e);
        }
    }
}
