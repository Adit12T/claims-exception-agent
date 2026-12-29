package io.github.adit12t.claims.service;

import org.springframework.transaction.support.TransactionOperations;

import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/**
 * Makes a change and its audit entries one unit: both are stored, or neither is. Without this, a crash between
 * the two leaves a decision nobody can explain, or an audit entry for something that never happened.
 *
 * <p>The lock covers the commit, because the next audit entry needs the hash of the last committed one.
 */
public final class Ledger {

    private final TransactionOperations tx;
    private final ReentrantLock lock = new ReentrantLock();

    public Ledger(TransactionOperations tx) {
        this.tx = tx;
    }

    /** For in-memory stores, which have no transactions. */
    public static Ledger inMemory() {
        return new Ledger(TransactionOperations.withoutTransaction());
    }

    /** Returns what {@code work} returns. Keep the work short: no model call and no network call in here. */
    public boolean write(BooleanSupplier work) {
        lock.lock();
        try {
            return Boolean.TRUE.equals(tx.execute(status -> work.getAsBoolean()));
        } finally {
            lock.unlock();
        }
    }

    public void run(Runnable work) {
        write(() -> {
            work.run();
            return true;
        });
    }
}
