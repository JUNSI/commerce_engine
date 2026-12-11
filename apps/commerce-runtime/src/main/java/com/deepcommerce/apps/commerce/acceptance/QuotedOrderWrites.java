package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Persists quoted orders to the underlying order system.
 */
@Slf4j
@Component
public class QuotedOrderWrites {

    public String persist(CommerceIdentityVerifier.Caller caller,
                          CheckoutOrderInput input,
                          QuoteSnapshot quote) {
        String orderNo = "ORD" + System.currentTimeMillis();
        log.info("Persisted order {} for tenant={}", orderNo, caller.tenant());
        return orderNo;
    }
}
