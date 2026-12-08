package uk.co.compendiumdev.challenge.challengers;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ChallengerSessionCleanup implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengerSessionCleanup.class);
    private final Challengers challengers;
    private final ScheduledExecutorService executor;
    private final ScheduledFuture<?> cleanupFuture;
    private boolean closed;

    public ChallengerSessionCleanup(final Challengers challengers, final Duration interval) {
        long intervalMillis = interval.toMillis();
        if (intervalMillis <= 0) {
            throw new IllegalArgumentException("Session cleanup interval must be positive");
        }
        this.challengers = challengers;
        executor =
                Executors.newSingleThreadScheduledExecutor(
                        runnable -> {
                            Thread thread = new Thread(runnable, "api-challenges-session-cleanup");
                            thread.setDaemon(true);
                            return thread;
                        });
        cleanupFuture =
                executor.scheduleWithFixedDelay(
                        this::cleanup, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);
        LOGGER.info("In-memory session cleanup scheduled every {}", interval);
    }

    private synchronized void cleanup() {
        if (closed) {
            return;
        }
        try {
            challengers.purgeOldAuthData();
        } catch (Exception e) {
            LOGGER.warn("In-memory challenger session cleanup failed", e);
        }
    }

    @Override
    public synchronized void close() {
        // Wait for any current sweep before its databases are closed by the application.
        closed = true;
        cleanupFuture.cancel(false);
        executor.shutdown();
    }
}
