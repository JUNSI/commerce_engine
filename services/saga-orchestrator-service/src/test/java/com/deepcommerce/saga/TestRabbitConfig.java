package com.deepcommerce.saga;

import org.springframework.amqp.rabbit.config.AbstractRabbitListenerContainerFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Test-only guard: common-event's custom RabbitListenerContainerFactory ignores
 * spring.rabbitmq.listener.simple.auto-startup, so disable listener startup in tests.
 */
@Configuration
public class TestRabbitConfig {
    @Bean
    static BeanPostProcessor disableRabbitListenerAutoStartup() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof AbstractRabbitListenerContainerFactory<?> factory) {
                    factory.setAutoStartup(false);
                }
                return bean;
            }
        };
    }
}
