package com.deepcommerce.platform.config;

import com.deepcommerce.platform.consumer.ConsumedEvent;
import com.deepcommerce.platform.dlq.DeadLetterEvent;
import com.deepcommerce.platform.outbox.OutboxEvent;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.context.annotation.ComponentScan;

@AutoConfiguration
@AutoConfigurationPackage(basePackageClasses = {ConsumedEvent.class, DeadLetterEvent.class, OutboxEvent.class})
@ComponentScan(basePackages = "com.deepcommerce.platform")
public class CommonEventAutoConfiguration {
}
