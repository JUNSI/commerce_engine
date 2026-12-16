package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.platform.consumer.InboxReconciliationRequiredException;
import com.deepcommerce.platform.consumer.InvalidInboxEventException;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

/** Operator-requested publication of a single already-published local order projection. */
@Slf4j
@Service
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="ce.order-search.replay.enabled", havingValue="true")
@Profile("commerce-api & !commerce-worker")
public class OrderSearchReplayCommand {
    private final ObjectProvider<OrderSearchReplayAuthority> authority;
    private final OrderSearchProjectionOrigin origins;
    private final RabbitTemplate rabbit;

    OrderSearchReplayCommand(ObjectProvider<OrderSearchReplayAuthority> authority,
            OrderSearchProjectionOrigin origins, RabbitTemplate rabbit) {
        this.authority = authority;
        this.origins = origins;
        this.rabbit = rabbit;
    }

    /** Returns the original ID after broker confirmation of the private projection queue. */
    public String replay(String authorization, TransactionScope scope, String eventId) {
        if (authorization == null || authorization.isBlank() || scope == null) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var grant = authority.getIfUnique();
        if (grant == null) {
            throw unavailable();
        }
        if (!grant.allows(authorization, scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        if (eventId == null || !eventId.matches("[A-Za-z0-9._:-]{1,64}")) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Projection replay requires an independent broker operation");
        }
        OrderSearchProjectionOrigin.Source source;
        try {
            source = origins.load(eventId);
        } catch (InvalidInboxEventException | InboxReconciliationRequiredException failure) {
            throw new DcException(DcErrorCode.NOT_FOUND);
        }
        var snapshot = source.snapshot();
        if (!snapshot.tenantId().equals(scope.getTenantId()) || !snapshot.maisonId().equals(scope.getMaisonId())
                || !snapshot.marketId().equals(scope.getMarketId())
                || !snapshot.sellingLegalEntityId().equals(scope.getSellingEntityId())) {
            throw new DcException(DcErrorCode.NOT_FOUND);
        }
        if (!source.published()) {
            throw new DcException(DcErrorCode.CONFLICT);
        }
        try {
            var receipt = ConfirmedOutboxPublisher.publish(rabbit, "", OrderSearchWorkerConfiguration.QUEUE,
                    source.envelope(), UUID.randomUUID().toString(), Duration.ofSeconds(5));
            if (!receipt.routed()) {
                log.warn("Order search replay did not reach the queue for event {} (ack {}, returned {})",
                        eventId, receipt.acknowledged(), receipt.returned());
                throw unavailable();
            }
            log.info("Order search replay routed for tenant {} with original event {}",
                    scope.getTenantId(), source.envelope().getId());
            return source.envelope().getId();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (ExecutionException | TimeoutException | AmqpException | IllegalStateException failure) {
            log.warn("Order search replay broker failure for event {} ({})", eventId, failure.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }
}
