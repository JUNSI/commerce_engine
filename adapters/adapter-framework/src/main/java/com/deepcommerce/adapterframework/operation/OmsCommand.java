package com.deepcommerce.adapterframework.operation;

/** Transport references only: no invented order, stock, price or reservation facts. */
public sealed interface OmsCommand permits OmsCommand.Handoff, OmsCommand.QueryOriginal {
    record Handoff(String orderReference) implements OmsCommand {
        public Handoff {
            if (orderReference == null || orderReference.isBlank()) throw new IllegalArgumentException("Order reference required");
        }
    }

    record QueryOriginal(String originalRequestReference, String externalOperationId) implements OmsCommand {
        public QueryOriginal {
            if (originalRequestReference == null || originalRequestReference.isBlank()) {
                throw new IllegalArgumentException("Original request reference required");
            }
            if (externalOperationId != null && externalOperationId.isBlank()) throw new IllegalArgumentException("Blank external operation ID");
        }

        public boolean conflictsWithExternalOperationId(String observedId) {
            return externalOperationId != null && observedId != null && !externalOperationId.equals(observedId);
        }
    }
}
