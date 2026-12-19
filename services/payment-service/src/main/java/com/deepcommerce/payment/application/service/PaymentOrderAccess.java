package com.deepcommerce.payment.application.service;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Trusted Payment boundary. Implementations must authenticate the credential and check
 * current permissions for the exact operation and tenant before resolving an order.
 * For READ and CANCEL the target is the original payment number, not a caller-supplied order.
 */
public interface PaymentOrderAccess {
    enum Action { CREATE, PREAUTHORIZE, READ, CANCEL }

    record Order(String issuer, String subject, String tenant, String maison, String market,
                 String sellingEntity, String channel, long orderId, String orderNo,
                 String quoteId, String releaseId, String merchantId, String method,
                 BigDecimal amount, String currency, Instant expiresAt) {}

    Order authorize(String credential, String tenant, String channel, Action action, String target);

    /**
     * Read an already authenticated channel confirmation from Payment's own evidence.
     * This method must not initiate an external side effect or convert an unknown result to success.
     */
    interface ChannelEvidence {
        Confirmation confirmed(Action action, Order order, String commandKey, String originalAuthorization);
    }

    record Confirmation(Action action, String commandKey, String merchantId, String orderNo,
                        String currency, BigDecimal amount, String reference, String originalAuthorization) {}
}
