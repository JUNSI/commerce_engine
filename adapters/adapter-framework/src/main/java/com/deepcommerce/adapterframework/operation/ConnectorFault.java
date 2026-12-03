package com.deepcommerce.adapterframework.operation;

/** Transport classification; deliberately carries no raw response body or credentials. */
public final class ConnectorFault extends RuntimeException {
    public enum Kind { MISCONFIGURED, UNAVAILABLE, UNCERTAIN }
    private final Kind kind;

    public ConnectorFault(Kind kind) {
        super(kind.name());
        this.kind = kind;
    }

    public Kind kind() { return kind; }
}
