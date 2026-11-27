package co.ehealth.platform.core.tenant;

public class InvalidSmsSettingsException extends RuntimeException {
    public InvalidSmsSettingsException(String message) {
        super(message);
    }
}
