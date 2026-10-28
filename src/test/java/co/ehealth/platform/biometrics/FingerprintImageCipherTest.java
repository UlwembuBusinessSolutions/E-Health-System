package co.ehealth.platform.biometrics;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FingerprintImageCipherTest {

    private final FingerprintImageCipher cipher =
            new FingerprintImageCipher(Base64.getEncoder().encodeToString(new byte[32]));

    private final byte[] png = "not really a png, but bytes all the same".getBytes();

    @Test
    void roundTripsUnderTheSameKey() {
        byte[] blob = cipher.encrypt(png, "fingerprints/demo_clinic/a");

        assertFalse(new String(blob).contains("bytes all the same"));
        assertArrayEquals(png, cipher.decrypt(blob, "fingerprints/demo_clinic/a"));
    }

    @Test
    void aBlobMovedUnderAnotherKeyDoesNotDecrypt() {
        byte[] blob = cipher.encrypt(png, "fingerprints/demo_clinic/a");

        assertThrows(IllegalStateException.class, () -> cipher.decrypt(blob, "fingerprints/demo_clinic/b"));
    }

    @Test
    void aTamperedBlobDoesNotDecrypt() {
        byte[] blob = cipher.encrypt(png, "k");
        blob[blob.length - 1] ^= 1;

        assertThrows(IllegalStateException.class, () -> cipher.decrypt(blob, "k"));
    }

    @Test
    void refusesAKeyOfTheWrongLength() {
        assertThrows(IllegalStateException.class,
                () -> new FingerprintImageCipher(Base64.getEncoder().encodeToString(new byte[16])));
    }
}
