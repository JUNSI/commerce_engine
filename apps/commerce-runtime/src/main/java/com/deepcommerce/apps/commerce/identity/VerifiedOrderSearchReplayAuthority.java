package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.apps.commerce.projection.OrderSearchReplayAuthority;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import static com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind.SERVICE;
import static com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation.ORDER_SEARCH_REPLAY;

@Service
@Profile("commerce-api & !commerce-worker")
@ConditionalOnProperty(name = "ce.order-search.replay.enabled", havingValue = "true")
final class VerifiedOrderSearchReplayAuthority implements OrderSearchReplayAuthority {
    private final CommerceIdentityVerifier verifier;

    VerifiedOrderSearchReplayAuthority(CommerceIdentityVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    public boolean allows(String authorization, TransactionScope scope) {
        if (scope == null) return false;
        var proof = verifier.authorizeWrite(authorization, scope.tenantId(), SERVICE, ORDER_SEARCH_REPLAY, scope);
        proof.require(ORDER_SEARCH_REPLAY, scope);
        return true;
    }
}
