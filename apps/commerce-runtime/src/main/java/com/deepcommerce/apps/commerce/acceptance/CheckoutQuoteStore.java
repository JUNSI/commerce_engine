package com.deepcommerce.apps.commerce.acceptance;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory quote store for checkout requests.
 * Stores quote snapshots keyed by correlation id.
 */
@Component
public class CheckoutQuoteStore {

    private final Map<String, QuoteSnapshot> store = new ConcurrentHashMap<>();

    public void save(String correlationId, QuoteSnapshot snapshot) {
        store.put(correlationId, snapshot);
    }

    public QuoteSnapshot get(String correlationId) {
        return store.get(correlationId);
    }
}
