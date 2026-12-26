package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;

import java.util.Set;

/**
 * Typed inbox consumer contract. Implementations declare the exact event types they handle;
 * the listener dispatches only to registered handlers through {@link InboxProcessor}
 * (deduplication, aggregate-version ordering and transactional rollback).
 */
public interface InboxEventHandler {
    String handlerName();
    Set<String> eventTypes();
    void handle(CloudEvent event) throws Exception;
}
