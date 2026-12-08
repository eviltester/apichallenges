package uk.co.compendiumdev.challenge;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class ChallengerSessionCleanupConfigTest {
    @Test
    void absentOverrideUsesTenMinutes() {
        Assertions.assertEquals(
                Duration.ofMinutes(10), ChallengerConfig.sessionCleanupInterval(Map.of()));
    }

    @Test
    void environmentOverrideChangesTheInterval() {
        Assertions.assertEquals(
                Duration.ofMinutes(3),
                ChallengerConfig.sessionCleanupInterval(
                        Map.of(ChallengerConfig.SESSION_CLEANUP_INTERVAL_ENV, " 3 ")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "0", "-1", "abc", "1.5", "9223372036854775807"})
    void invalidOverrideFallsBackToTenMinutes(final String value) {
        Assertions.assertEquals(
                Duration.ofMinutes(10),
                ChallengerConfig.sessionCleanupInterval(
                        Map.of(ChallengerConfig.SESSION_CLEANUP_INTERVAL_ENV, value)));
    }
}
