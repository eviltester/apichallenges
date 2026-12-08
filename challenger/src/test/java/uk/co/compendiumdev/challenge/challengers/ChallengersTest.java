package uk.co.compendiumdev.challenge.challengers;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import uk.co.compendiumdev.challenge.CHALLENGE;
import uk.co.compendiumdev.challenge.ChallengerAuthData;
import uk.co.compendiumdev.thingifier.core.EntityRelModel;

public class ChallengersTest {

    @Test
    void canPurgeUserData() throws NoSuchFieldException, IllegalAccessException {

        EntityRelModel erModel = new EntityRelModel();
        erModel.createInstanceDatabaseIfNotExisting("an-active-user");

        int originalNumberOfDatabases = erModel.getDatabaseNames().size();

        Challengers challengers = new Challengers(erModel, Arrays.asList(CHALLENGE.values()));

        challengers.setMultiPlayerMode();

        ChallengerAuthData challenger = challengers.createNewChallenger();
        String guid = challenger.getXChallenger();
        erModel.createInstanceDatabaseIfNotExisting(guid);

        // hack last accessed time so that we can purge it
        Field lastAccessedField = ChallengerAuthData.class.getDeclaredField("lastAccessed");
        lastAccessedField.setAccessible(true);
        lastAccessedField.set(challenger, 0L);
        Assertions.assertEquals(0, challenger.getLastAccessed());

        Assertions.assertTrue(erModel.getDatabaseNames().contains(guid));

        challengers.purgeOldAuthData();

        ChallengerAuthData purgedChallenger = challengers.getChallenger(guid);
        Assertions.assertNull(purgedChallenger);

        Assertions.assertEquals(originalNumberOfDatabases, erModel.getDatabaseNames().size());
        Assertions.assertTrue(erModel.getDatabaseNames().contains("an-active-user"));
        Assertions.assertFalse(erModel.getDatabaseNames().contains(guid));
    }

    @Test
    void purgeKeepsActiveUserData() {

        EntityRelModel erModel = new EntityRelModel();
        Challengers challengers = new Challengers(erModel, Arrays.asList(CHALLENGE.values()));
        challengers.setMultiPlayerMode();

        ChallengerAuthData challenger = challengers.createNewChallenger();
        String guid = challenger.getXChallenger();
        erModel.createInstanceDatabaseIfNotExisting(guid);

        challengers.purgeOldAuthData();

        Assertions.assertNotNull(challengers.getChallenger(guid));
        Assertions.assertTrue(erModel.getDatabaseNames().contains(guid));
    }

    @Test
    void refreshDuringExpiryScanPreservesTheSessionAndDatabase() throws Exception {
        CountDownLatch expiryRead = new CountDownLatch(1);
        CountDownLatch continueSweep = new CountDownLatch(1);
        AtomicBoolean firstRead = new AtomicBoolean(true);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (EntityRelModel model = new EntityRelModel()) {
            Challengers challengers = new Challengers(model, Arrays.asList(CHALLENGE.values()));
            challengers.setMultiPlayerMode();
            ChallengerAuthData challenger =
                    new ChallengerAuthData(challengers.getDefinedChallenges()) {
                        @Override
                        public long expiresAt() {
                            long expiry = super.expiresAt();
                            if (firstRead.compareAndSet(true, false)) {
                                expiryRead.countDown();
                                try {
                                    if (!continueSweep.await(5, TimeUnit.SECONDS)) {
                                        throw new IllegalStateException(
                                                "Timed out waiting for refresh");
                                    }
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                    throw new IllegalStateException(e);
                                }
                            }
                            return expiry;
                        }
                    };
            challengers.put(challenger);
            String guid = challenger.getXChallenger();
            model.createInstanceDatabaseIfNotExisting(guid);
            challenger.setAsExpired();

            Future<?> sweep = executor.submit(challengers::purgeOldAuthData);
            Assertions.assertTrue(expiryRead.await(5, TimeUnit.SECONDS));
            Assertions.assertSame(challenger, challengers.getChallenger(guid));
            continueSweep.countDown();
            sweep.get(5, TimeUnit.SECONDS);

            Assertions.assertTrue(challengers.inMemory(guid));
            Assertions.assertNotNull(model.getStore(guid));
        } finally {
            continueSweep.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void singlePlayerSessionIsNeverPurged() {
        Challengers challengers = new Challengers(null, Arrays.asList(CHALLENGE.values()));
        ChallengerAuthData singlePlayer = challengers.SINGLE_PLAYER;
        singlePlayer.setAsExpired();

        challengers.purgeOldAuthData();

        Assertions.assertSame(
                singlePlayer, challengers.getChallenger(Challengers.SINGLE_PLAYER_GUID));
    }
}
