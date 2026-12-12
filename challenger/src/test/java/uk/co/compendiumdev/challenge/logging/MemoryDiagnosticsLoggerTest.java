package uk.co.compendiumdev.challenge.logging;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uk.co.compendiumdev.challenge.ChallengerAuthData;
import uk.co.compendiumdev.challenge.challengers.Challengers;
import uk.co.compendiumdev.thingifier.core.EntityRelModel;

public class MemoryDiagnosticsLoggerTest {

    @Test
    void memoryLoggingIsEnabledByDefaultAndCanBeDisabled() {
        Assertions.assertTrue(MemoryDiagnosticsLogger.memoryLoggingEnabled(Map.of()));
        Assertions.assertFalse(
                MemoryDiagnosticsLogger.memoryLoggingEnabled(
                        Map.of(MemoryDiagnosticsLogger.MEMORY_LOG_ENV, "false")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"false", "FALSE", "0", "no", "off"})
    void commonFalseValuesDisableMemoryLogging(final String value) {
        Assertions.assertFalse(
                MemoryDiagnosticsLogger.memoryLoggingEnabled(
                        Map.of(MemoryDiagnosticsLogger.MEMORY_LOG_ENV, value)));
    }

    @Test
    void memoryLoggingIntervalDefaultsToFiveMinutes() {
        Assertions.assertEquals(
                MemoryDiagnosticsLogger.DEFAULT_INTERVAL_SECONDS,
                MemoryDiagnosticsLogger.memoryLogIntervalSeconds(Map.of()));
    }

    @Test
    void memoryLoggingIntervalHasAFloorToAvoidLogSpam() {
        Assertions.assertEquals(
                MemoryDiagnosticsLogger.MIN_INTERVAL_SECONDS,
                MemoryDiagnosticsLogger.memoryLogIntervalSeconds(
                        Map.of(MemoryDiagnosticsLogger.MEMORY_LOG_INTERVAL_SECONDS_ENV, "1")));
    }

    @Test
    void invalidMemoryLoggingIntervalUsesTheDefault() {
        for (String value : List.of("invalid", Long.toString(Long.MAX_VALUE))) {
            Assertions.assertEquals(
                    MemoryDiagnosticsLogger.DEFAULT_INTERVAL_SECONDS,
                    MemoryDiagnosticsLogger.memoryLogIntervalSeconds(
                            Map.of(
                                    MemoryDiagnosticsLogger.MEMORY_LOG_INTERVAL_SECONDS_ENV,
                                    value)));
        }
    }

    @Test
    void memorySnapshotReportsNonNegativeValues() {
        MemoryDiagnosticsLogger.MemorySnapshot snapshot = MemoryDiagnosticsLogger.snapshot();

        Assertions.assertTrue(snapshot.heapUsedBytes() >= 0L);
        Assertions.assertTrue(snapshot.heapCommittedBytes() >= 0L);
        Assertions.assertTrue(snapshot.heapMaxBytes() >= 0L);
        Assertions.assertTrue(snapshot.nonHeapUsedBytes() >= 0L);
        Assertions.assertTrue(snapshot.directMemoryUsedBytes() >= 0L);
        Assertions.assertTrue(snapshot.mappedMemoryUsedBytes() >= 0L);
        Assertions.assertTrue(snapshot.trackedUsedBytes() >= snapshot.heapUsedBytes());
    }

    @Test
    void challengerSnapshotReportsTrackedSessionsAndDatabases() {
        try (EntityRelModel model = new EntityRelModel()) {
            Challengers challengers = new Challengers(model, List.of());
            challengers.setMultiPlayerMode();
            ChallengerAuthData challenger = challengers.createNewChallenger();
            model.createInstanceDatabaseIfNotExisting(challenger.getXChallenger());

            MemoryDiagnosticsLogger.ChallengerStateSnapshot snapshot =
                    MemoryDiagnosticsLogger.challengerStateSnapshot(challengers);

            Assertions.assertTrue(snapshot.multiplayer());
            Assertions.assertEquals(1, snapshot.inMemoryChallengers());
            Assertions.assertEquals(model.getDatabaseNames().size(), snapshot.instanceDatabases());
        }
    }
}
