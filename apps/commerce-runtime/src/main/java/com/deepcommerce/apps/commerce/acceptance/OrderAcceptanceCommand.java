package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Command to accept a checkout order.
 * Orchestrates the order acceptance workflow.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderAcceptanceCommand {

    private final QuotedOrderWrites writes;

    public String acceptCheckout(CommerceIdentityVerifier.Caller caller,
                                  CheckoutOrderInput input,
                                  QuoteSnapshot quote) {
        log.info("Accepting checkout for tenant={}, channel={}", caller.tenant(), input.channel());
        return writes.persist(caller, input, quote);
    }
}
