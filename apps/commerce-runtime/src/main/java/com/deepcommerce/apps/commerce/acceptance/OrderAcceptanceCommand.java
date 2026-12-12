package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.ownership.ScopedCommandReceipts;
import com.deepcommerce.apps.commerce.projection.OrderSearchProjection;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxCreationFactsProvider;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.function.Supplier;

/** Focused CE acceptance port. Legacy HTTP/persistence paths retain their existing behavior.
 * This boundary accepts a draft plus a durable projection source, never a successful search operation. */
@Service
@Profile("commerce-api")
public class OrderAcceptanceCommand {
    public record AcceptedOrder(long orderId, long version, String projectionEventId) {}
    private final CommerceOwnershipOperations ownership;
    private final OrderRepository orders;
    private final OrderOwnershipRepository snapshots;
    private final ObjectProvider<OutboxCreationFactsProvider> factProviders;
    private final OutboxWriter outbox;
    private final ObjectMapper mapper;
    private final ScopedCommandReceipts receipts;
    private final CheckoutQuoteStore quotes;
    private final QuotedOrderWrites quotedOrders;

    public OrderAcceptanceCommand(CommerceOwnershipOperations ownership, OrderRepository orders,
            OrderOwnershipRepository snapshots, ObjectProvider<OutboxCreationFactsProvider> factProviders,
            OutboxWriter outbox, ObjectMapper mapper, ScopedCommandReceipts receipts,
            CheckoutQuoteStore quotes, QuotedOrderWrites quotedOrders) {
        this.ownership = ownership;
        this.orders = orders;
        this.snapshots = snapshots;
        this.factProviders = factProviders;
        this.outbox = outbox;
        this.mapper = mapper;
        this.receipts = receipts;
        this.quotes = quotes;
        this.quotedOrders = quotedOrders;
    }

    @Transactional
    public AcceptedOrder acceptOrder(Caller caller, TransactionScope scope, Order submitted) {
        return publish(scope, saveDraft(caller, scope, submitted));
    }

    /** Replays the receipt before obtaining a draft or consulting mutable order or publication state. */
    public AcceptedOrder acceptOrderIdempotently(Caller caller, TransactionScope scope, String key,
            byte[] canonicalRequestDigest, Supplier<Order> authorizedDraft) {
        return withReceipt(caller, scope, key, canonicalRequestDigest, false,
                () -> publish(scope, saveDraft(caller, scope, authorizedDraft.get())));
    }

    AcceptedOrder acceptCheckout(Caller caller, TransactionScope scope, String key, CheckoutOrderInput input,
            CheckoutAdmissionAuthority authority, boolean legacy) {
        return withReceipt(caller, scope, key, input.digest(), legacy, () -> {
            var cart = ownership.findCartByNumber(caller, scope, input.cartId());
            var prepared = authority.prepare(caller, scope, cart, input);
            if (prepared == null || prepared.quoteId() == null || prepared.draft() == null
                    || !input.channel().equals(prepared.draft().getChannel())) {
                throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
            }
            var quote = quotes.resolve(scope, cart.getId(), prepared.quoteId(), caller.checkoutDelegation());
            var submitted = prepared.draft();
            submitted.setTotalAmount(quote.total());
            submitted.setCurrency(quote.currency());
            var saved = saveDraft(caller, scope, submitted);
            quotedOrders.write(saved.getId(), scope, prepared.quoteId(), quote, input);
            return publish(scope, saved);
        });
    }

    private AcceptedOrder withReceipt(Caller caller, TransactionScope scope, String key, byte[] canonicalRequestDigest,
            boolean legacy, Supplier<AcceptedOrder> work) {
        Supplier<ScopedCommandReceipts.OrderResult> write = () -> {
            var order = work.get();
            return new ScopedCommandReceipts.OrderResult(order.orderId(), order.version(), order.projectionEventId());
        };
        var result = legacy ? receipts.executeLegacyOrderAcceptance(caller, scope, key, canonicalRequestDigest, write)
                : receipts.executeOrderAcceptance(caller, scope, key, canonicalRequestDigest, write);
        return new AcceptedOrder(result.orderId(), result.version(), result.projectionEventId());
    }

    private Order saveDraft(Caller caller, TransactionScope scope, Order submitted) {
        if (caller == null || caller.kind() != Kind.SERVICE || scope == null
                || !scope.tenantId().equals(caller.tenant())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        if (submitted == null || !"DRAFT".equals(submitted.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        var saved = ownership.saveNewOrder(caller.tenant(), scope, submitted);
        orders.flush();
        return saved;
    }

    private AcceptedOrder publish(TransactionScope scope, Order saved) {
        var provider = factProviders.getIfUnique();
        if (provider == null) throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        var pinned = snapshots.findOwnedOrder(saved.getId(), scope)
                .orElseThrow(() -> new DcException(DcErrorCode.FORBIDDEN));
        // Query the approved port using the durable numeric ID and compare the immutable origin before acceptance.
        var facts = provider.forAggregate("order", Long.toString(pinned.getId()));
        if (facts == null) throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        if (!scope.tenantId().value().equals(facts.tenantId())
                || !Objects.equals(pinned.getVersion(), facts.aggregateVersion())
                || !Objects.equals(pinned.getChannel(), facts.channel())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        try {
            var snapshot = OrderSearchProjection.capture(pinned, scope);
            var event = outbox.append(facts, "order", Long.toString(pinned.getId()), OrderSearchProjection.EVENT_TYPE,
                    mapper.writeValueAsString(snapshot), OrderSearchProjection.ROUTING_KEY);
            return new AcceptedOrder(pinned.getId(), pinned.getVersion(), event.getEventId());
        } catch (JsonProcessingException invalidSnapshot) {
            throw new IllegalStateException("Could not persist the accepted order projection", invalidSnapshot);
        }
    }
}
