package com.deepcommerce.order.application.service;

import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.ScopeIdentifier;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Standalone compatibility boundary. No default grant or caller-supplied ownership. */
public interface StandaloneOrderAuthority {
    /** Authenticate the credential and check the current scope and operation grant. */
    Buyer verify(String authorization, String tenant, Operation operation);

    /** Check the entire submitted intent against a trusted quote and return server values only.
     * The fingerprint must bind the immutable quote, pinned release, lines and all accepted request fields. */
    Draft authorizeDraft(Buyer buyer, String channel, Map<String, Object> intent);

    enum Operation { CREATE, READ }

    record Buyer(String issuer, String subject, long customerId, String tenant,
                 String maison, String market, String sellingEntity) {
        public Buyer {
            if (issuer == null || issuer.isBlank() || subject == null || subject.isBlank()
                    || !ScopeIdentifier.isTenant(tenant) || !ScopeIdentifier.isExact(maison)
                    || !ScopeIdentifier.isExact(market) || !ScopeIdentifier.isExact(sellingEntity)) {
                throw new DcException(DcErrorCode.FORBIDDEN);
            }
        }
    }

    record Draft(BigDecimal amount, String currency, List<OrderItem> items, String fingerprint, String releaseId) {
        public Draft {
            if (amount == null || currency == null || currency.isBlank()
                    || fingerprint == null || fingerprint.isBlank()
                    || releaseId == null || releaseId.isBlank() || releaseId.length() > 128) {
                throw new DcException(DcErrorCode.FORBIDDEN);
            }
            items = List.copyOf(items);
        }
    }
}
