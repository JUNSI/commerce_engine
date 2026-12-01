package com.deepcommerce.platform.config;

import com.deepcommerce.platform.outbox.OutboxLeaseService;
import com.deepcommerce.platform.outbox.OutboxRelayPoller;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Explicit-import-only configuration: shared platform component scans must not activate workers.
 * Each owning application publishes through its own datasource. Commerce imports this only in its worker. */
@EnableScheduling
@Import({RabbitEventConfig.class, OutboxLeaseService.class, OutboxRelayPoller.class})
public class OutboxRelayConfiguration {
}
