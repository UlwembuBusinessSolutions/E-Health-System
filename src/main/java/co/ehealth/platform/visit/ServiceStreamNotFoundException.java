package co.ehealth.platform.visit;

public class ServiceStreamNotFoundException extends RuntimeException {
    public ServiceStreamNotFoundException() {
        super("Stream not found.");
    }
}
