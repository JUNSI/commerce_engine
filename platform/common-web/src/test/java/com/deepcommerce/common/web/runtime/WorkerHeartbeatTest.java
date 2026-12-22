package com.deepcommerce.common.web.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class WorkerHeartbeatTest {

    @TempDir
    Path tempDir;

    @Test
    void writesTimestampWhenConfigured() throws Exception {
        Path beatFile = tempDir.resolve("nested/worker.heartbeat");
        WorkerHeartbeat heartbeat = new WorkerHeartbeat();
        ReflectionTestUtils.setField(heartbeat, "heartbeatFile", beatFile.toString());
        ReflectionTestUtils.setField(heartbeat, "heartbeatIntervalMs", 15_000L);

        heartbeat.initialize();
        assertTrue(Files.exists(beatFile));
        String first = Files.readString(beatFile);
        assertTrue(first.endsWith("\n"));
        assertFalse(first.isBlank());

        heartbeat.beat();
        assertTrue(Files.readString(beatFile).endsWith("\n"));
    }

    @Test
    void doesNothingWhenPathIsBlank() {
        WorkerHeartbeat heartbeat = new WorkerHeartbeat();
        ReflectionTestUtils.setField(heartbeat, "heartbeatFile", "");
        assertDoesNotThrow(heartbeat::initialize);
        assertDoesNotThrow(heartbeat::beat);
    }
}
