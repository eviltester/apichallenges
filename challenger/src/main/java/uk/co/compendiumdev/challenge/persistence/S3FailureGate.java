package uk.co.compendiumdev.challenge.persistence;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import software.amazon.awssdk.services.s3.model.S3Exception;

final class S3FailureGate {

    static final Duration DEFAULT_LOG_INTERVAL = Duration.ofMinutes(5);

    private static final Set<String> AUTHENTICATION_ERROR_CODES =
            Set.of(
                    "accessdenied",
                    "expiredtoken",
                    "invalidaccesskeyid",
                    "invalidsignature",
                    "invalidtoken",
                    "signaturedoesnotmatch");

    private final Clock clock;
    private final Duration logInterval;
    private boolean operationsDisabled;
    private Instant nextRetryableFailureLog = Instant.MIN;
    private int suppressedRetryableFailures;

    S3FailureGate(final Clock clock) {
        this(clock, DEFAULT_LOG_INTERVAL);
    }

    S3FailureGate(final Clock clock, final Duration logInterval) {
        this.clock = clock;
        this.logInterval = logInterval;
    }

    synchronized boolean operationsDisabled() {
        return operationsDisabled;
    }

    synchronized FailureDecision register(final Throwable failure) {
        S3Exception s3Failure = findS3Failure(failure);
        if (isAuthenticationFailure(s3Failure)) {
            boolean shouldLog = !operationsDisabled;
            operationsDisabled = true;
            return FailureDecision.authenticationFailure(shouldLog, s3Failure);
        }

        Instant now = clock.instant();
        if (now.isBefore(nextRetryableFailureLog)) {
            suppressedRetryableFailures++;
            return FailureDecision.suppressed();
        }

        int previouslySuppressed = suppressedRetryableFailures;
        suppressedRetryableFailures = 0;
        nextRetryableFailureLog = now.plus(logInterval);
        return FailureDecision.retryableFailure(previouslySuppressed);
    }

    private static boolean isAuthenticationFailure(final S3Exception failure) {
        if (failure == null) {
            return false;
        }
        if (failure.statusCode() == 401 || failure.statusCode() == 403) {
            return true;
        }
        return AUTHENTICATION_ERROR_CODES.contains(errorCode(failure).toLowerCase(Locale.ROOT));
    }

    private static S3Exception findS3Failure(final Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof S3Exception) {
                return (S3Exception) current;
            }
            current = current.getCause();
        }
        return null;
    }

    private static String errorCode(final S3Exception failure) {
        if (failure == null
                || failure.awsErrorDetails() == null
                || failure.awsErrorDetails().errorCode() == null) {
            return "";
        }
        return failure.awsErrorDetails().errorCode();
    }

    record FailureDecision(
            boolean shouldLog,
            boolean operationsDisabled,
            int suppressedFailures,
            String errorCode,
            int statusCode,
            String requestId) {

        static FailureDecision authenticationFailure(
                final boolean shouldLog, final S3Exception failure) {
            return new FailureDecision(
                    shouldLog,
                    true,
                    0,
                    S3FailureGate.errorCode(failure),
                    failure.statusCode(),
                    failure.requestId());
        }

        static FailureDecision retryableFailure(final int suppressedFailures) {
            return new FailureDecision(true, false, suppressedFailures, "", 0, "");
        }

        static FailureDecision suppressed() {
            return new FailureDecision(false, false, 0, "", 0, "");
        }
    }
}
