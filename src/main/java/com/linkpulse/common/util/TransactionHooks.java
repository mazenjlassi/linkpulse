package com.linkpulse.common.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Runs side effects (cache invalidation) only after the surrounding database transaction commits.
 * This prevents a concurrent request from re-populating the cache with data that is about to be rolled back,
 * and prevents clients from observing a cache eviction for a transaction that never committed.
 */
public final class TransactionHooks {

    private static final Logger log = LoggerFactory.getLogger(TransactionHooks.class);

    private TransactionHooks() {
    }

    public static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    runSafely(action);
                }
            });
        } else {
            runSafely(action);
        }
    }

    private static void runSafely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ex) {
            // The database commit already succeeded; never fail the caller because a cache eviction failed.
            // The entry will expire via TTL (or be overwritten on the next cache-aside load).
            log.warn("Post-commit action failed: {}", ex.getMessage());
        }
    }
}
