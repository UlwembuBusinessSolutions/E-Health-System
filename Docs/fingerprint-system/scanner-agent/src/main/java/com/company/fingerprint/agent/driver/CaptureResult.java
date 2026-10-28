package com.company.fingerprint.agent.driver;

/**
 * A captured fingerprint.
 *
 * @param png     the fingerprint image as a grayscale PNG (vendor-neutral; the backend builds the template)
 * @param width   image width in pixels
 * @param height  image height in pixels
 * @param dpi     scanner resolution (most optical scanners are 500 dpi)
 * @param quality 0-100 quality score from the SDK
 */
public record CaptureResult(byte[] png, int width, int height, int dpi, int quality) {}
