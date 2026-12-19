package com.deepcommerce.platform.consumer;

/** Existing history cannot establish a safe result. Preserve the delivery for explicit reconciliation. */
public final class InboxReconciliationRequiredException extends IllegalStateException {
    public InboxReconciliationRequiredException(String message) { super(message); }
}
