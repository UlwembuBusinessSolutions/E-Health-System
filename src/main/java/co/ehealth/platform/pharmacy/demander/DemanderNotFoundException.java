package co.ehealth.platform.pharmacy.demander;

public class DemanderNotFoundException extends RuntimeException {

    public DemanderNotFoundException() {
        super("That demander no longer exists.");
    }
}
