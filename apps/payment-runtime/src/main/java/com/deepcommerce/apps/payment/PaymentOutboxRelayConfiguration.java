package com.deepcommerce.apps.payment;

import com.deepcommerce.platform.outbox.OutboxLeaseService;
import com.deepcommerce.platform.outbox.OutboxRelayPoller;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;

/** Outbox relay runs only in the dedicated payment-worker role. */
@Configuration
@Profile("payment-worker")
@Import({OutboxRelayPoller.class, OutboxLeaseService.class})
public class PaymentOutboxRelayConfiguration {
}
