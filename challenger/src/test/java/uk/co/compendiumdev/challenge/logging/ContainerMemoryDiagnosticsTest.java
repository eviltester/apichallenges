package uk.co.compendiumdev.challenge.logging;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class ContainerMemoryDiagnosticsTest {

    @TempDir Path tempDirectory;

    @Test
    void readsProcessAndCgroupMemoryInBytes() throws IOException {
        Path processStatus = tempDirectory.resolve("status");
        Path memoryCurrent = tempDirectory.resolve("memory.current");
        Path memoryStat = tempDirectory.resolve("memory.stat");
        Files.writeString(processStatus, "Name:\tjava\nVmRSS:\t1234 kB\nThreads:\t12\n");
        Files.writeString(memoryCurrent, "943718400\n");
        Files.writeString(memoryStat, "anon 524288000\nfile 314572800\nkernel 10485760\n");

        ContainerMemoryDiagnostics.Snapshot snapshot =
                ContainerMemoryDiagnostics.snapshot(processStatus, memoryCurrent, memoryStat);

        Assertions.assertEquals(1234L * 1024L, snapshot.processRssBytes());
        Assertions.assertEquals(943718400L, snapshot.cgroupMemoryBytes());
        Assertions.assertEquals(524288000L, snapshot.cgroupAnonBytes());
        Assertions.assertEquals(314572800L, snapshot.cgroupFileBytes());
        Assertions.assertEquals(10485760L, snapshot.cgroupKernelBytes());
    }

    @Test
    void reportsMissingContainerFilesAsUnavailable() {
        Path missing = tempDirectory.resolve("missing");

        ContainerMemoryDiagnostics.Snapshot snapshot =
                ContainerMemoryDiagnostics.snapshot(missing, missing, missing);

        Assertions.assertEquals(-1L, snapshot.processRssBytes());
        Assertions.assertEquals(-1L, snapshot.cgroupMemoryBytes());
        Assertions.assertEquals(-1L, snapshot.cgroupAnonBytes());
        Assertions.assertEquals(-1L, snapshot.cgroupFileBytes());
        Assertions.assertEquals(-1L, snapshot.cgroupKernelBytes());
    }
}
