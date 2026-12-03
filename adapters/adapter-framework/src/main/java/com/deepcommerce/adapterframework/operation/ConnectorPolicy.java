package com.deepcommerce.adapterframework.operation;

import java.time.Duration;

/** Technical resource limits, configured independently per connector/tenant scope. */
public record ConnectorPolicy(Duration timeout, int maxConcurrent, int queryAttempts) {
    public ConnectorPolicy {
        if (timeout == null || timeout.isZero() || timeout.isNegative() || timeout.toMillis() < 1
                || maxConcurrent < 1 || queryAttempts < 1) throw new IllegalArgumentException("Invalid connector limits");
    }

    public static ConnectorPolicy defaults() { return new ConnectorPolicy(Duration.ofSeconds(5), 4, 3); }
}
