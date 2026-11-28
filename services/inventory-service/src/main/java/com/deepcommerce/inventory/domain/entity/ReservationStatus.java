package com.deepcommerce.inventory.domain.entity;

/**
 * Reservation status state machine (R2-703).
 * HELD→RESERVED→CONFIRMED/RELEASED/EXPIRED with TTL matrix.
 */
public enum ReservationStatus {
    HELD("HELD"),
    RESERVED("RESERVED"),
    CONFIRMED("CONFIRMED"),
    RELEASED("RELEASED"),
    EXPIRED("EXPIRED");

    private final String value;

    ReservationStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public boolean canTransitionTo(ReservationStatus target) {
        return switch (this) {
            case HELD -> target == RESERVED || target == RELEASED || target == EXPIRED;
            case RESERVED -> target == CONFIRMED || target == RELEASED || target == EXPIRED;
            case CONFIRMED, RELEASED, EXPIRED -> false;
        };
    }

    public static ReservationStatus fromValue(String value) {
        for (ReservationStatus status : values()) {
            if (status.value.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown reservation status: " + value);
    }
}
