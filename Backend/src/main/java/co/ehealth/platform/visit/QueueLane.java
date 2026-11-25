package co.ehealth.platform.visit;

import org.springframework.util.StringUtils;

import java.util.Locale;

// One line people wait in, for filtering the queue and calling the next
// person. Every stream has its own line (and its own ticket letter), the
// pharmacy has one, and walk-ins who still have to register wait in
// REGISTRATION until reception registers them.
//
// name is REGISTRATION, PHARMACY or a stream's code. Streams live in
// Settings (ServiceStream), so this is a value rather than a fixed list; a
// stream code can never be REGISTRATION or PHARMACY (V70's CHECK).
public record QueueLane(String name) {

    public static final QueueLane REGISTRATION = new QueueLane("REGISTRATION");
    public static final QueueLane PHARMACY = new QueueLane("PHARMACY");

    public QueueLane {
        if (!StringUtils.hasText(name)) {
            throw new IllegalArgumentException("A queue lane needs a name");
        }
        name = name.trim().toUpperCase(Locale.ROOT);
    }

    public static QueueLane stream(String streamCode) {
        return new QueueLane(streamCode);
    }

    // The line a token is served in: a walk-in is in REGISTRATION until they
    // are registered, then in their stream. Used where order matters (calling
    // out of turn, queue positions), since a walk-in can't be seen in their
    // stream before registering.
    public static QueueLane of(QueueToken token) {
        if (token.isAwaitingRegistration()) {
            return REGISTRATION;
        }
        if (token.getTokenType() == TokenType.PHARMACY) {
            return PHARMACY;
        }
        return stream(token.getServiceStream());
    }

    // What the queue page shows when this line's filter is picked. A stream
    // shows every ticket with its letter, walk-ins included (they are marked
    // "Not registered"): reception thinks in tickets, and A003 belongs under
    // Acute even before its holder has registered. REGISTRATION shows the
    // walk-ins of every stream.
    public boolean shows(QueueToken token) {
        if (equals(REGISTRATION)) {
            return token.isAwaitingRegistration();
        }
        if (equals(PHARMACY)) {
            return token.getTokenType() == TokenType.PHARMACY;
        }
        return token.getTokenType() == TokenType.STANDARD && token.getServiceStream().equals(name);
    }
}
