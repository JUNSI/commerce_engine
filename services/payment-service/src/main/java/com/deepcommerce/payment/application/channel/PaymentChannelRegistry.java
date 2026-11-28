package com.deepcommerce.payment.application.channel;

import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class PaymentChannelRegistry {
    private final List<PaymentChannel> channels;
    private final Map<String, PaymentChannel> registry = new HashMap<>();

    public PaymentChannelRegistry(List<PaymentChannel> channels) {
        this.channels = channels;
    }

    @PostConstruct
    public void init() {
        for (PaymentChannel ch : channels) {
            registry.put(ch.getName(), ch);
        }
    }

    public PaymentChannel get(String name) {
        PaymentChannel ch = registry.get(name);
        if (ch == null) {
            throw new IllegalArgumentException("Unsupported payment channel: " + name);
        }
        return ch;
    }

    public boolean supports(String name) {
        return registry.containsKey(name);
    }
}
