package com.deepcommerce.apps.commerce.ownership;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Duration;

@Component
@Profile("commerce-worker")
public class CommerceOrderExportWorker {
    private final OrderExportJobStore jobs;
    private final OrderCsvRenderer csv;
    private final ObjectProvider<OrderExportArtifacts> artifacts;
    private final Duration lease;

    CommerceOrderExportWorker(OrderExportJobStore jobs, OrderCsvRenderer csv, ObjectProvider<OrderExportArtifacts> artifacts,
            @Value("${ce.order-csv-export.lease-ms:300000}") long leaseMs) {
        if (leaseMs <= 0) {
            throw new IllegalArgumentException("Order export lease must be positive");
        }
        this.jobs = jobs;
        this.csv = csv;
        this.artifacts = artifacts;
        this.lease = Duration.ofMillis(leaseMs);
    }

    @Scheduled(cron = "${ce.order-csv-export.cron:-}")
    public void poll() throws IOException {
        processOne();
    }

    public boolean processOne() throws IOException {
        var storage = artifacts.getIfUnique();
        if (storage == null) {
            return false;
        }
        var selected = jobs.claim(lease);
        if (selected.isEmpty()) {
            return false;
        }
        var claim = selected.orElseThrow();
        int count;
        try (var staging = storage.create(claim.token())) {
            count = Math.toIntExact(csv.write(claim.scope(), claim.filter(), staging));
        } catch (IOException | RuntimeException failure) {
            try {
                storage.discard(claim.token());
            } catch (IOException | RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
        // Retain the sealed artifact if the database commit outcome cannot be determined.
        if (!jobs.complete(claim, count)) {
            storage.discard(claim.token());
            return false;
        }
        return true;
    }
}
