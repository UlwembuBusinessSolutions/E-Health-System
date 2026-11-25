package co.ehealth.platform.core.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

// Runs a side effect (an email) only once the current transaction has
// committed, so nobody is told about a change that then rolled back. Outside
// a transaction it runs at once. A failure is logged, never thrown: the change
// itself has already been saved.
public final class AfterCommit {

    private static final Logger log = LoggerFactory.getLogger(AfterCommit.class);

    private AfterCommit() {
    }

    public static void run(String what, Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            runSafely(what, action);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                runSafely(what, action);
            }
        });
    }

    private static void runSafely(String what, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.warn("After-commit action failed: {}", what, e);
        }
    }
}
