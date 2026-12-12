package uk.co.compendiumdev.challenge.logging;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class ContainerMemoryDiagnostics {

    private static final Path PROCESS_STATUS = Path.of("/proc/self/status");
    private static final Path CGROUP_MEMORY_CURRENT = Path.of("/sys/fs/cgroup/memory.current");
    private static final Path CGROUP_MEMORY_STAT = Path.of("/sys/fs/cgroup/memory.stat");

    private ContainerMemoryDiagnostics() {}

    static Snapshot snapshot() {
        return snapshot(PROCESS_STATUS, CGROUP_MEMORY_CURRENT, CGROUP_MEMORY_STAT);
    }

    static Snapshot snapshot(
            final Path processStatus, final Path memoryCurrent, final Path memoryStat) {
        long processRssBytes = namedValue(readLines(processStatus), "VmRSS:", 1024L);
        long cgroupMemoryBytes = readSingleValue(memoryCurrent);
        List<String> stats = readLines(memoryStat);
        return new Snapshot(
                processRssBytes,
                cgroupMemoryBytes,
                namedValue(stats, "anon", 1L),
                namedValue(stats, "file", 1L),
                namedValue(stats, "kernel", 1L));
    }

    private static List<String> readLines(final Path path) {
        try {
            return Files.readAllLines(path);
        } catch (IOException | SecurityException e) {
            return List.of();
        }
    }

    private static long readSingleValue(final Path path) {
        try {
            return parseNonNegativeLong(Files.readString(path).trim());
        } catch (IOException | SecurityException e) {
            return -1L;
        }
    }

    private static long namedValue(
            final List<String> lines, final String name, final long multiplier) {
        for (String line : lines) {
            if (!line.startsWith(name + " ") && !line.startsWith(name + "\t")) {
                continue;
            }
            String[] parts = line.substring(name.length()).trim().split("\\s+");
            long value = parseNonNegativeLong(parts[0]);
            if (value < 0 || value > Long.MAX_VALUE / multiplier) {
                return -1L;
            }
            return value * multiplier;
        }
        return -1L;
    }

    private static long parseNonNegativeLong(final String text) {
        try {
            return Math.max(Long.parseLong(text), -1L);
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    record Snapshot(
            long processRssBytes,
            long cgroupMemoryBytes,
            long cgroupAnonBytes,
            long cgroupFileBytes,
            long cgroupKernelBytes) {}
}
