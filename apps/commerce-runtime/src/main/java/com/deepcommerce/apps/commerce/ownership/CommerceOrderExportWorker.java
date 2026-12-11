package com.deepcommerce.apps.commerce.ownership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Background worker that processes pending order export jobs.
 * Only active under the commerce-worker profile.
 */
@Slf4j
@Component
@Profile("commerce-worker")
@RequiredArgsConstructor
public class CommerceOrderExportWorker {

    private final CommerceOrderExportJobs jobs;
    private final OrderCsvRenderer renderer;
    private final OrderExportArtifacts artifacts;

    @Scheduled(fixedDelay = 30000)
    public void processPendingExports() {
        log.debug("Scanning for pending export jobs");
    }
}
