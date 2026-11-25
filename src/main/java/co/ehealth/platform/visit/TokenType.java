package co.ehealth.platform.visit;

// Which kind of queue a token waits in. STANDARD tokens wait in their
// service stream's queue at a clinic; PHARMACY tokens wait at the pharmacy
// (ticket letter P), either issued there directly from the reception desk
// for medicine collection or transferred there after a consultation.
public enum TokenType {
    STANDARD,
    PHARMACY;

    // The letter printed on the ticket: P for pharmacy, otherwise the stream's
    // (Settings -> Streams).
    public String prefixFor(ServiceStream stream) {
        return this == PHARMACY ? "P" : stream.getTicketLetter();
    }
}
