package com.deepcommerce.order;

import com.deepcommerce.order.adapter.amqp.OrderEventConfiguration;
import com.deepcommerce.order.application.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@Testcontainers
class OrderEventCutoverTest {
    @Container
    final RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.12-alpine");

    private static final List<String> QUEUES = List.of(
            "order.payment.completed", "order.oms.allocated", "order.logistics.delivered");

    private ApplicationContextRunner messaging() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RabbitAutoConfiguration.class))
                .withUserConfiguration(OrderEventConfiguration.class)
                .withBean(OrderService.class, () -> mock(OrderService.class))
                .withPropertyValues("spring.rabbitmq.host=" + rabbit.getHost(),
                        "spring.rabbitmq.port=" + rabbit.getAmqpPort(),
                        "spring.rabbitmq.username=" + rabbit.getAdminUsername(),
                        "spring.rabbitmq.password=" + rabbit.getAdminPassword(),
                        "spring.rabbitmq.listener.simple.auto-startup=true");
    }

    @Test
    void cutoverLeavesAllThreeMessagesReadyWithoutDispatchingByBareOrderId() {
        String event = "{\"tenantId\":\"other\",\"orderId\":41}";
        var cutover = messaging().withPropertyValues("ce.order.checkout-cutover.enabled=true",
                "spring.rabbitmq.publisher-confirm-type=simple");
        cutover.run(context -> {
            var template = context.getBean(RabbitTemplate.class);
            assertThat(context.getBean(RabbitListenerEndpointRegistry.class).getListenerContainers()).isEmpty();
            for (String queue : QUEUES) {
                template.invoke(operations -> {
                    operations.convertAndSend(queue, event);
                    operations.waitForConfirmsOrDie(5000);
                    return null;
                });
            }
            verifyNoInteractions(context.getBean(OrderService.class));
        });
        // Restart against the same broker with an existing backlog.
        cutover.run(context -> {
            var template = context.getBean(RabbitTemplate.class);
            assertThat(context.getBean(RabbitListenerEndpointRegistry.class).getListenerContainers()).isEmpty();
            for (String queue : QUEUES) {
                template.execute(channel -> {
                    var state = channel.queueDeclarePassive(queue);
                    assertThat(state.getConsumerCount()).isZero();
                    assertThat(state.getMessageCount()).isOne();
                    return null;
                });
                // Only the test consumes the retained message to verify the original payload.
                assertThat(template.receiveAndConvert(queue, 2000)).isEqualTo(event);
            }
            verifyNoInteractions(context.getBean(OrderService.class));
        });
    }

    @Test
    void explicitlyDisabledCutoverRegistersAllHandlers() {
        messaging().withPropertyValues("ce.order.checkout-cutover.enabled=false").run(context ->
                assertThat(context.getBean(RabbitListenerEndpointRegistry.class).getListenerContainers()).hasSize(3));
    }

    @Test
    void defaultModeStillDispatchesLegacyEvents() {
        messaging().run(context -> {
            var template = context.getBean(RabbitTemplate.class);
            var service = context.getBean(OrderService.class);
            for (String queue : QUEUES) {
                template.convertAndSend(queue, "{\"orderId\":42}");
            }
            verify(service, timeout(5000)).onPaymentCompleted(42L);
            verify(service, timeout(5000)).onOmsAllocated(42L);
            verify(service, timeout(5000)).onLogisticsDelivered(42L);
            verifyNoMoreInteractions(service);
        });
    }
}
