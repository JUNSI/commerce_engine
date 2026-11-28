package com.deepcommerce.adapterframework.http;

/**
 * Simple per-request budget tracker propagated via ThreadLocal.
 * Decrements on each downstream call; when exhausted, short-circuits.
 */
public class ResilienceBudget {

    private static final ThreadLocal<Integer> BUDGET = ThreadLocal.withInitial(() -> 3);

    public static void init(int budget) {
        BUDGET.set(budget);
    }

    public static int getRemaining() {
        return BUDGET.get();
    }

    public static boolean consume() {
        int remaining = BUDGET.get();
        if (remaining <= 0) {
            return false;
        }
        BUDGET.set(remaining - 1);
        return true;
    }

    public static void clear() {
        BUDGET.remove();
    }
}
