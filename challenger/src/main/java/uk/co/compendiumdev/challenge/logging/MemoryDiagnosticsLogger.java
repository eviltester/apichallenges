package uk.co.compendiumdev.challenge.logging;

import java.lang.management.BufferPoolMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.ToLongFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.co.compendiumdev.challenge.challengers.Challengers;

public final class MemoryDiagnosticsLogger implements AutoCloseable {

    public static final String MEMORY_LOG_ENV = "API_CHALLENGES_MEMORY_LOG";
    public static final String MEMORY_LOG_INTERVAL_SECONDS_ENV =
            "API_CHALLENGES_MEMORY_LOG_INTERVAL_SECONDS";
    public static final long DEFAULT_INTERVAL_SECONDS = 300L;
    static final long MIN_INTERVAL_SECONDS = 30L;

    private static final Logger LOGGER = LoggerFactory.getLogger(MemoryDiagnosticsLogger.class);

    private final Challengers challengers;
    private final ScheduledExecutorService executor;
    private final ScheduledFuture<?> loggingFuture;
    private final AtomicLong heapUsedHighWatermarkBytes = new AtomicLong(0L);
    private final AtomicLong trackedUsedHighWatermarkBytes = new AtomicLong(0L);
    private final AtomicLong lastGcCollections = new AtomicLong(-1L);
    private final AtomicLong lastGcTimeMillis = new AtomicLong(-1L);
    private boolean closed;

    private MemoryDiagnosticsLogger() {
        challengers = null;
        executor = null;
        loggingFuture = null;
        closed = true;
    }

    MemoryDiagnosticsLogger(final Challengers challengers, final Duration interval) {
        if (challengers == null) {
            throw new IllegalArgumentException("Challengers are required for memory diagnostics");
        }
        long intervalMillis = interval.toMillis();
        if (intervalMillis <= 0L) {
            throw new IllegalArgumentException("Memory diagnostic interval must be positive");
        }

        this.challengers = challengers;
        executor =
                Executors.newSingleThreadScheduledExecutor(
                        runnable -> {
                            Thread thread =
                                    new Thread(runnable, "api-challenges-memory-diagnostics");
                            thread.setDaemon(true);
                            return thread;
                        });

        logSafely("startup");
        loggingFuture =
                executor.scheduleWithFixedDelay(
                        () -> logSafely("periodic"),
                        intervalMillis,
                        intervalMillis,
                        TimeUnit.MILLISECONDS);
        LOGGER.info("Periodic memory diagnostics scheduled every {}", interval);
    }

    public static MemoryDiagnosticsLogger start(
            final Challengers challengers, final Map<String, String> environment) {
        if (!memoryLoggingEnabled(environment)) {
            LOGGER.info("Periodic memory diagnostics disabled. env={}", MEMORY_LOG_ENV);
            return new MemoryDiagnosticsLogger();
        }
        return new MemoryDiagnosticsLogger(
                challengers, Duration.ofSeconds(memoryLogIntervalSeconds(environment)));
    }

    static boolean memoryLoggingEnabled(final Map<String, String> environment) {
        if (environment == null) {
            return true;
        }
        String configured = environment.get(MEMORY_LOG_ENV);
        if (configured == null) {
            return true;
        }
        String value = configured.trim().toLowerCase(Locale.ROOT);
        return !(value.equals("false")
                || value.equals("0")
                || value.equals("no")
                || value.equals("off"));
    }

    static long memoryLogIntervalSeconds(final Map<String, String> environment) {
        String configured =
                environment == null ? null : environment.get(MEMORY_LOG_INTERVAL_SECONDS_ENV);
        if (configured == null) {
            return DEFAULT_INTERVAL_SECONDS;
        }

        try {
            long configuredSeconds = Long.parseLong(configured.trim());
            if (configuredSeconds > Long.MAX_VALUE / 1000L) {
                throw new NumberFormatException("Interval is too large");
            }
            return Math.max(configuredSeconds, MIN_INTERVAL_SECONDS);
        } catch (NumberFormatException e) {
            LOGGER.warn(
                    "Invalid {} value '{}'; using {} seconds",
                    MEMORY_LOG_INTERVAL_SECONDS_ENV,
                    sanitizeLogValue(configured),
                    DEFAULT_INTERVAL_SECONDS);
            return DEFAULT_INTERVAL_SECONDS;
        }
    }

    static MemorySnapshot snapshot() {
        MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
        MemoryUsage heapUsage = memoryBean.getHeapMemoryUsage();
        MemoryUsage nonHeapUsage = memoryBean.getNonHeapMemoryUsage();

        long heapUsedBytes = Math.max(heapUsage.getUsed(), 0L);
        long heapCommittedBytes = Math.max(heapUsage.getCommitted(), 0L);
        long heapMaxBytes = Math.max(heapUsage.getMax(), 0L);
        long nonHeapUsedBytes = Math.max(nonHeapUsage.getUsed(), 0L);
        long directMemoryUsedBytes = bufferPoolMemoryUsed("direct");
        long mappedMemoryUsedBytes = bufferPoolMemoryUsed("mapped");
        long trackedUsedBytes =
                heapUsedBytes + nonHeapUsedBytes + directMemoryUsedBytes + mappedMemoryUsedBytes;

        return new MemorySnapshot(
                heapUsedBytes,
                heapCommittedBytes,
                heapMaxBytes,
                nonHeapUsedBytes,
                directMemoryUsedBytes,
                mappedMemoryUsedBytes,
                trackedUsedBytes);
    }

    static ChallengerStateSnapshot challengerStateSnapshot(final Challengers challengers) {
        int instanceDatabases =
                challengers.getErModel() == null
                        ? -1
                        : challengers.getErModel().getDatabaseNames().size();
        return new ChallengerStateSnapshot(
                challengers.isMultiPlayerMode(),
                challengers.getChallengerGuids().size(),
                instanceDatabases);
    }

    private void logSafely(final String event) {
        try {
            logSnapshot(event);
        } catch (RuntimeException e) {
            LOGGER.warn("Memory diagnostic failed. event={}", event, e);
        }
    }

    private synchronized void logSnapshot(final String event) {
        if (closed) {
            return;
        }

        MemorySnapshot memory = snapshot();
        long heapHighWatermark = maxAndGet(heapUsedHighWatermarkBytes, memory.heapUsedBytes());
        long trackedHighWatermark =
                maxAndGet(trackedUsedHighWatermarkBytes, memory.trackedUsedBytes());
        LOGGER.info(
                "Memory high-watermark. event={} heapUsedMb={} heapCommittedMb={} heapMaxMb={} "
                        + "heapUsedHighWatermarkMb={} nonHeapUsedMb={} directMemoryUsedMb={} "
                        + "mappedMemoryUsedMb={} trackedUsedMb={} trackedUsedHighWatermarkMb={}",
                event,
                toMegabytes(memory.heapUsedBytes()),
                toMegabytes(memory.heapCommittedBytes()),
                toMegabytes(memory.heapMaxBytes()),
                toMegabytes(heapHighWatermark),
                toMegabytes(memory.nonHeapUsedBytes()),
                toMegabytes(memory.directMemoryUsedBytes()),
                toMegabytes(memory.mappedMemoryUsedBytes()),
                toMegabytes(memory.trackedUsedBytes()),
                toMegabytes(trackedHighWatermark));

        ContainerMemoryDiagnostics.Snapshot container = ContainerMemoryDiagnostics.snapshot();
        long gcCollections = gcTotal(GarbageCollectorMXBean::getCollectionCount);
        long gcTimeMillis = gcTotal(GarbageCollectorMXBean::getCollectionTime);
        LOGGER.info(
                "Memory diagnostic. event={} processRssMb={} cgroupMemoryMb={} cgroupAnonMb={} "
                        + "cgroupFileMb={} cgroupKernelMb={} liveThreads={} "
                        + "gcCollectionsSinceLast={} gcTimeMsSinceLast={}",
                event,
                megabytesOrUnknown(container.processRssBytes()),
                megabytesOrUnknown(container.cgroupMemoryBytes()),
                megabytesOrUnknown(container.cgroupAnonBytes()),
                megabytesOrUnknown(container.cgroupFileBytes()),
                megabytesOrUnknown(container.cgroupKernelBytes()),
                ManagementFactory.getThreadMXBean().getThreadCount(),
                counterDelta(lastGcCollections, gcCollections),
                counterDelta(lastGcTimeMillis, gcTimeMillis));

        ChallengerStateSnapshot challengerState = challengerStateSnapshot(challengers);
        LOGGER.info(
                "Challenger state snapshot. event={} multiplayer={} inMemoryChallengers={} "
                        + "instanceDatabases={}",
                event,
                challengerState.multiplayer(),
                challengerState.inMemoryChallengers(),
                challengerState.instanceDatabases());
    }

    private static long gcTotal(final ToLongFunction<GarbageCollectorMXBean> getter) {
        return ManagementFactory.getGarbageCollectorMXBeans().stream()
                .mapToLong(bean -> Math.max(getter.applyAsLong(bean), 0L))
                .sum();
    }

    private static long counterDelta(final AtomicLong previous, final long current) {
        long last = previous.getAndSet(current);
        return last < 0L || current < last ? 0L : current - last;
    }

    private static long bufferPoolMemoryUsed(final String poolName) {
        List<BufferPoolMXBean> bufferPools =
                ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class);
        return bufferPools.stream()
                .filter(pool -> poolName.equalsIgnoreCase(pool.getName()))
                .mapToLong(pool -> Math.max(pool.getMemoryUsed(), 0L))
                .sum();
    }

    private static long maxAndGet(final AtomicLong currentMax, final long candidate) {
        long previousMax;
        do {
            previousMax = currentMax.get();
            if (candidate <= previousMax) {
                return previousMax;
            }
        } while (!currentMax.compareAndSet(previousMax, candidate));
        return candidate;
    }

    private static String megabytesOrUnknown(final long bytes) {
        return bytes < 0L ? "-" : Long.toString(toMegabytes(bytes));
    }

    private static long toMegabytes(final long bytes) {
        return bytes / (1024L * 1024L);
    }

    private static String sanitizeLogValue(final String value) {
        return value == null ? "" : value.replaceAll("[\\r\\n\\t]", " ");
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        loggingFuture.cancel(false);
        executor.shutdown();
    }

    static final class MemorySnapshot {
        private final long heapUsedBytes;
        private final long heapCommittedBytes;
        private final long heapMaxBytes;
        private final long nonHeapUsedBytes;
        private final long directMemoryUsedBytes;
        private final long mappedMemoryUsedBytes;
        private final long trackedUsedBytes;

        private MemorySnapshot(
                final long heapUsedBytes,
                final long heapCommittedBytes,
                final long heapMaxBytes,
                final long nonHeapUsedBytes,
                final long directMemoryUsedBytes,
                final long mappedMemoryUsedBytes,
                final long trackedUsedBytes) {
            this.heapUsedBytes = heapUsedBytes;
            this.heapCommittedBytes = heapCommittedBytes;
            this.heapMaxBytes = heapMaxBytes;
            this.nonHeapUsedBytes = nonHeapUsedBytes;
            this.directMemoryUsedBytes = directMemoryUsedBytes;
            this.mappedMemoryUsedBytes = mappedMemoryUsedBytes;
            this.trackedUsedBytes = trackedUsedBytes;
        }

        long heapUsedBytes() {
            return heapUsedBytes;
        }

        long heapCommittedBytes() {
            return heapCommittedBytes;
        }

        long heapMaxBytes() {
            return heapMaxBytes;
        }

        long nonHeapUsedBytes() {
            return nonHeapUsedBytes;
        }

        long directMemoryUsedBytes() {
            return directMemoryUsedBytes;
        }

        long mappedMemoryUsedBytes() {
            return mappedMemoryUsedBytes;
        }

        long trackedUsedBytes() {
            return trackedUsedBytes;
        }
    }

    record ChallengerStateSnapshot(
            boolean multiplayer, int inMemoryChallengers, int instanceDatabases) {}
}
