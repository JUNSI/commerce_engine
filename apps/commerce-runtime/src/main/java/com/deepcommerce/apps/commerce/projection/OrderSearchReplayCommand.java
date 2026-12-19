package com.deepcommerce.apps.commerce.projection;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Command to replay order search projections from the event log.
 */
@Slf4j
@RequiredArgsConstructor
public class OrderSearchReplayCommand {

    private final OrderSearchProjectionReader reader;

    public void replay(String tenantId) {
        log.info("Replaying order search projections for tenant={}", tenantId);
    }
}
