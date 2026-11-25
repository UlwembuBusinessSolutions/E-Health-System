package co.ehealth.platform.visit;

// A stream or sub-stream can't be saved or used as given (a letter another
// stream already prints, a name already taken, a stream that is switched
// off, ...). The message says what to fix.
public class InvalidServiceStreamException extends RuntimeException {
    public InvalidServiceStreamException(String message) {
        super(message);
    }
}
