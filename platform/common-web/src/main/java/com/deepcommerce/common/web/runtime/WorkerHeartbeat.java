package com.deepcommerce.common.web.runtime;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;

/**
 * Lightweight worker heartbeat used by Kubernetes liveness/readiness probes for
 * non-HTTP worker roles. The beat file is only written when
 * {@code ce.worker.heartbeat-file} (or CE_WORKER_HEARTBEAT_FILE) is configured, so
 * local and test runs have no side effects. A stale or missing file means the worker
 * scheduler/event loop is not healthy even if the JVM process is still alive.
 */
@Slf4j
public class WorkerHeartbeat {

    @Value("${ce.worker.heartbeat-file:${CE_WORKER_HEARTBEAT_FILE:}}")
    private String heartbeatFile;

    @Value("${ce.worker.heartbeat-interval-ms:15000}")
    private long heartbeatIntervalMs;

    @PostConstruct
    public void initialize() {
        writeBeat();
    }

    @Scheduled(fixedDelayString = "${ce.worker.heartbeat-interval-ms:15000}",
        initialDelayString = "${ce.worker.heartbeat-interval-ms:15000}")
    public void beat() {
        writeBeat();
    }

    private void writeBeat() {
        if (heartbeatFile == null || heartbeatFile.isBlank()) {
            return;
        }
        try {
            Path path = Path.of(heartbeatFile.trim());
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            String content = Instant.now().toString() + "\n";
            Files.writeString(path, content, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        } catch (Exception e) {
            log.warn("Worker heartbeat write failed for {} (interval={}ms): {}",
                heartbeatFile, heartbeatIntervalMs, e.getMessage());
        }
    }
}
