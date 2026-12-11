package com.deepcommerce.platform.outbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxReliabilityTest {

    @Mock
    private OutboxEventRepository repository;

    @InjectMocks
    private OutboxWriter outboxWriter;

    @Test
    void enqueueRequiresExistingTransaction() {
        assertThatThrownBy(() -> outboxWriter.enqueue("order", "123", "OrderCreated", "{}", "orders"))
            .isInstanceOf(Exception.class);
    }
}
