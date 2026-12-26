package com.deepcommerce.order;

import com.deepcommerce.order.adapter.amqp.OrderEventPublisher;
import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderIdempotencyRecord;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.order.domain.repository.OrderIdempotencyRepository;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.order.domain.service.OrderStateMachine;
import com.deepcommerce.order.infrastructure.event.OrderSearchEventListener;
import com.deepcommerce.order.infrastructure.grpc.RiskCheckClient;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderCreationOwnershipTest {
    @Mock OrderRepository orders;
    @Mock OrderItemRepository items;
    @Mock OrderIdempotencyRepository receipts;
    @Mock OrderStateMachine states;
    @Mock OrderEventPublisher events;
    @Mock RiskCheckClient risk;
    @Mock OrderSearchEventListener search;
    @Mock Consumer<Order> bindOwner;
    @InjectMocks OrderService service;

    private Order create(String digest) {
        return service.createOrder(31L, new BigDecimal("12.50"), "CNY", List.of(new OrderItem()),
                "WEB", "scoped-key", digest, bindOwner);
    }

    private void assignIdOnInsert() {
        when(orders.save(any())).thenAnswer(call -> {
            Order order = call.getArgument(0);
            order.setId(101L);
            return order;
        });
    }

    @Test
    void bindsPersistedIdentityBeforeWritingItemsReceiptAndEvent() {
        assignIdOnInsert();
        Order result = create("digest");
        var sequence = inOrder(orders, bindOwner, items, receipts, events);
        sequence.verify(orders).save(same(result));
        sequence.verify(bindOwner).accept(same(result));
        sequence.verify(items).save(argThat(item -> Long.valueOf(101).equals(item.getOrderId())));
        sequence.verify(receipts).save(argThat(receipt -> Long.valueOf(101).equals(receipt.getOrderId())
                && result.getOrderNo().equals(receipt.getOrderNo()) && "digest".equals(receipt.getRequestHash())
                && "scoped-key".equals(receipt.getBizKey())));
        sequence.verify(events).publishOrderCreated(result.getOrderNo());
        verifyNoMoreInteractions(bindOwner, items, events);
    }

    @Test
    void ownershipFailureAbortsBeforeItemsReceiptAndEvent() {
        assignIdOnInsert();
        var failure = new IllegalStateException("ownership insert failed");
        doThrow(failure).when(bindOwner).accept(any());
        assertThatThrownBy(() -> create("digest")).isSameAs(failure);
        verify(receipts, never()).save(any());
        verifyNoInteractions(items, events);
    }

    @Test
    void originalNumberReplayAndDigestConflictNeverReassignOwnership() {
        var existing = new Order();
        existing.setOrderNo("ORIGINAL-31");
        var receipt = new OrderIdempotencyRecord();
        receipt.setOrderNo(existing.getOrderNo());
        receipt.setRequestHash("digest");
        when(receipts.findByBizKey("scoped-key")).thenReturn(Optional.of(receipt));
        when(orders.findByOrderNo(existing.getOrderNo())).thenReturn(Optional.of(existing));

        assertThat(create("digest")).isSameAs(existing);
        assertThatThrownBy(() -> create("other")).isInstanceOfSatisfying(DcException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(DcErrorCode.CONFLICT));

        verify(orders).findByOrderNo(existing.getOrderNo());
        verifyNoMoreInteractions(orders);
        verify(receipts, never()).save(any());
        verifyNoInteractions(bindOwner, items, events, search);
    }
}
