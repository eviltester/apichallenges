package uk.co.compendiumdev.challenge.challengers;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import uk.co.compendiumdev.challenge.CHALLENGE;
import uk.co.compendiumdev.challenge.ChallengerAuthData;
import uk.co.compendiumdev.thingifier.core.EntityRelModel;

public class ChallengerSessionCleanupTest {
    @Test
    void scheduledSweepRemovesExpiredSessionsWithoutRequests() throws InterruptedException {
        CountDownLatch swept = new CountDownLatch(1);
        try (EntityRelModel model = new EntityRelModel()) {
            Challengers challengers =
                    new Challengers(model, List.of(CHALLENGE.values())) {
                        @Override
                        public void purgeOldAuthData() {
                            super.purgeOldAuthData();
                            swept.countDown();
                        }
                    };
            challengers.setMultiPlayerMode();
            ChallengerAuthData expired = challengers.createNewChallenger();
            model.createInstanceDatabaseIfNotExisting(expired.getXChallenger());
            expired.setAsExpired();

            ChallengerSessionCleanup cleanup =
                    new ChallengerSessionCleanup(challengers, Duration.ofMillis(10));
            try (cleanup) {
                Assertions.assertTrue(swept.await(5, TimeUnit.SECONDS), "No scheduled sweep ran");
                Assertions.assertFalse(challengers.inMemory(expired.getXChallenger()));
                Assertions.assertNull(model.getStore(expired.getXChallenger()));
            }
        }
    }

    @Test
    void scheduledSweepsContinueAfterAFailure() throws InterruptedException {
        CountDownLatch retried = new CountDownLatch(1);
        AtomicInteger attempts = new AtomicInteger();
        Challengers challengers =
                new Challengers(null, List.of()) {
                    @Override
                    public void purgeOldAuthData() {
                        if (attempts.incrementAndGet() == 1) {
                            throw new IllegalStateException("Simulated sweep failure");
                        }
                        retried.countDown();
                    }
                };
        ChallengerSessionCleanup cleanup =
                new ChallengerSessionCleanup(challengers, Duration.ofMillis(10));
        try (cleanup) {
            Assertions.assertTrue(retried.await(5, TimeUnit.SECONDS), "Sweep was not retried");
        }
    }

    @Test
    void closingCleanupTerminatesItsWorker() throws InterruptedException {
        CountDownLatch swept = new CountDownLatch(1);
        AtomicReference<Thread> worker = new AtomicReference<>();
        Challengers challengers =
                new Challengers(null, List.of()) {
                    @Override
                    public void purgeOldAuthData() {
                        worker.set(Thread.currentThread());
                        swept.countDown();
                    }
                };
        ChallengerSessionCleanup cleanup =
                new ChallengerSessionCleanup(challengers, Duration.ofMillis(10));
        try (cleanup) {
            Assertions.assertTrue(swept.await(5, TimeUnit.SECONDS), "No scheduled sweep ran");
        }
        worker.get().join(5000);
        Assertions.assertFalse(worker.get().isAlive(), "Cleanup worker survived shutdown");
    }
}
