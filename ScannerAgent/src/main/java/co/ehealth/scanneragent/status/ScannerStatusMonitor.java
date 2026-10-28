package co.ehealth.scanneragent.status;

import co.ehealth.scanneragent.capture.ScanException;
import co.ehealth.scanneragent.driver.ScannerDriver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

// Notices the scanner being plugged in or pulled out while the agent runs, so the
// operator is told straight away (TrayNotifier) instead of finding out mid-capture.
// When a scanner appears it is opened right away: the Kojak takes a few seconds
// to initialise, better spent now than when a patient is waiting, and a scanner
// that can't be opened is reported as a problem rather than as "ready".
@Component
public class ScannerStatusMonitor {

    private static final Logger log = LoggerFactory.getLogger(ScannerStatusMonitor.class);

    public enum State {
        CONNECTED,
        NOT_CONNECTED,
        PROBLEM
    }

    public record Status(State state, String deviceModel, String message) {
    }

    private final ScannerDriver driver;
    private final List<Consumer<Status>> listeners = new CopyOnWriteArrayList<>();
    private volatile Status current;

    public ScannerStatusMonitor(ScannerDriver driver) {
        this.driver = driver;
    }

    public void addListener(Consumer<Status> listener) {
        listeners.add(listener);
    }

    public Status current() {
        Status status = current;
        return status != null ? status : check();
    }

    @Scheduled(initialDelay = 1_000, fixedDelay = 2_000)
    public void poll() {
        // Never probe the USB device while a capture is using it.
        if (!driver.isBusy()) {
            check();
        }
    }

    public synchronized Status check() {
        Status next;
        if (driver.isConnected()) {
            try {
                driver.warmUp();
                next = new Status(State.CONNECTED, driver.model(), null);
            } catch (ScanException e) {
                next = new Status(State.PROBLEM, driver.model(), e.getMessage());
            }
        } else {
            String problem = driver.problem();
            next = new Status(State.NOT_CONNECTED, driver.model(),
                    problem != null ? problem : "No fingerprint scanner is plugged into this PC.");
        }
        Status previous = current;
        current = next;
        if (previous == null || previous.state() != next.state()) {
            log.info("Scanner status: {} ({})", next.state(),
                    next.state() == State.CONNECTED ? next.deviceModel() : next.message());
            for (Consumer<Status> listener : listeners) {
                listener.accept(next);
            }
        }
        return next;
    }
}
