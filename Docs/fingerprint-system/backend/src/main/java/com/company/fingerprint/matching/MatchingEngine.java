package com.company.fingerprint.matching;

import com.company.fingerprint.service.FingerprintException;
import com.machinezoo.sourceafis.FingerprintImage;
import com.machinezoo.sourceafis.FingerprintImageOptions;
import com.machinezoo.sourceafis.FingerprintMatcher;
import com.machinezoo.sourceafis.FingerprintTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Wraps SourceAFIS (open-source fingerprint matcher). This is the only class that
 * knows about the matching library: to switch to a commercial matcher later,
 * replace this class and keep the rest.
 */
@Component
public class MatchingEngine {

    /** Turns a scanner image (PNG/BMP/JPEG bytes) into a template of ridge features. */
    public FingerprintTemplate extract(byte[] image, int dpi) {
        try {
            FingerprintImage img = new FingerprintImage(image, new FingerprintImageOptions().dpi(dpi));
            return new FingerprintTemplate(img);
        } catch (RuntimeException e) {
            throw new FingerprintException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_IMAGE",
                    "Could not read the fingerprint image");
        }
    }

    public byte[] serialize(FingerprintTemplate template) {
        return template.toByteArray();
    }

    public FingerprintTemplate deserialize(byte[] data) {
        return new FingerprintTemplate(data);
    }

    /** Build once per probe, then call match() for each candidate (it caches work internally). */
    public FingerprintMatcher matcherFor(FingerprintTemplate probe) {
        return new FingerprintMatcher(probe);
    }
}
