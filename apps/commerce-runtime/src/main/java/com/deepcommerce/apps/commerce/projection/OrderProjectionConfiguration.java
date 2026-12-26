package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.order.infrastructure.event.OrderProjectionCapture;
import com.deepcommerce.order.infrastructure.event.OrderSearchEventListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile({"commerce-api", "commerce-worker"})
@ConditionalOnProperty(name = "ce.order-search.capture-enabled", havingValue = "true")
@Import({OrderProjectionCapture.class, OrderSearchEventListener.class})
class OrderProjectionConfiguration {}
