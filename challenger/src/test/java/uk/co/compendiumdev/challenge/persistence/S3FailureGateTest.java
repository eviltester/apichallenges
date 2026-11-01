package uk.co.compendiumdev.challenge.persistence;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.s3.model.S3Exception;

public class S3FailureGateTest {

    private static final Instant NOW = Instant.parse("2026-11-01T10:00:00Z");

    @Test
    void authenticationFailureDisablesOperationsAndIsReportedOnlyOnce() {
        S3FailureGate gate = new S3FailureGate(Clock.fixed(NOW, ZoneOffset.UTC));
        S3Exception failure = signatureMismatch();

        S3FailureGate.FailureDecision first = gate.register(failure);
        S3FailureGate.FailureDecision second = gate.register(failure);

        Assertions.assertTrue(first.shouldLog());
        Assertions.assertTrue(first.operationsDisabled());
        Assertions.assertEquals("SignatureDoesNotMatch", first.errorCode());
        Assertions.assertEquals(403, first.statusCode());
        Assertions.assertEquals("request-123", first.requestId());
        Assertions.assertFalse(second.shouldLog());
        Assertions.assertTrue(second.operationsDisabled());
        Assertions.assertTrue(gate.operationsDisabled());
    }

    @Test
    void retryableFailuresAreRateLimitedAndReportSuppressedCount() {
        MutableClock clock = new MutableClock(NOW);
        S3FailureGate gate = new S3FailureGate(clock, Duration.ofMinutes(5));

        S3FailureGate.FailureDecision first = gate.register(new IllegalStateException("offline"));
        S3FailureGate.FailureDecision second = gate.register(new IllegalStateException("offline"));
        clock.advance(Duration.ofMinutes(5));
        S3FailureGate.FailureDecision third = gate.register(new IllegalStateException("offline"));

        Assertions.assertTrue(first.shouldLog());
        Assertions.assertFalse(first.operationsDisabled());
        Assertions.assertFalse(second.shouldLog());
        Assertions.assertTrue(third.shouldLog());
        Assertions.assertEquals(1, third.suppressedFailures());
        Assertions.assertFalse(gate.operationsDisabled());
    }

    private static S3Exception signatureMismatch() {
        S3Exception.Builder builder = S3Exception.builder();
        builder.message("The request signature does not match");
        builder.statusCode(403);
        builder.requestId("request-123");
        builder.awsErrorDetails(
                AwsErrorDetails.builder()
                        .errorCode("SignatureDoesNotMatch")
                        .errorMessage("The request signature does not match")
                        .serviceName("S3")
                        .build());
        return (S3Exception) builder.build();
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(final Instant now) {
            this.now = now;
        }

        void advance(final Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
