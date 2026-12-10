package com.deepcommerce.apps.commerce.acceptance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Exact amounts and provenance returned by an authorized pricing source for one checkout version. */
record QuoteSnapshot(long cartId, long cartVersion, String currency, String priceSource, String priceVersion,
                     RoundingMode roundingMode, Instant expiresAt, List<Line> lines, List<Adjustment> adjustments) {

    QuoteSnapshot {
        if (cartId <= 0 || cartVersion < 0 || currency == null || !currency.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Invalid quote checkout identity");
        }
        text(priceSource, 64);
        text(priceVersion, 128);
        Objects.requireNonNull(roundingMode, "Missing applied rounding mode");
        expiresAt = Objects.requireNonNull(expiresAt, "Missing expiry").truncatedTo(ChronoUnit.MICROS);
        lines = List.copyOf(lines);
        if (lines.isEmpty() || lines.size() > 200) {
            throw new IllegalArgumentException("Invalid number of quote lines");
        }
        var lineIds = new HashSet<Long>();
        for (var line : lines) {
            if (!lineIds.add(line.cartLineId())) {
                throw new IllegalArgumentException("Duplicate quoted cart line");
            }
        }
        adjustments = checkedAdjustments(adjustments);
        payable(total(lines, adjustments));
    }

    BigDecimal total() {
        return total(lines, adjustments);
    }

    record Line(long cartLineId, long cartLineVersion, String sku, int quantity, BigDecimal unitPrice,
                List<Adjustment> adjustments) {
        Line {
            if (cartLineId <= 0 || cartLineVersion < 0 || quantity <= 0) {
                throw new IllegalArgumentException("Invalid quote line identity");
            }
            text(sku, 64);
            unitPrice = payable(unitPrice);
            adjustments = checkedAdjustments(adjustments);
            payable(total(unitPrice, quantity, adjustments));
        }

        BigDecimal total() {
            return total(unitPrice, quantity, adjustments);
        }

        private static BigDecimal total(BigDecimal unitPrice, int quantity, List<Adjustment> adjustments) {
            return unitPrice.multiply(BigDecimal.valueOf(quantity)).add(sumAdjustments(adjustments));
        }
    }

    record Adjustment(String code, BigDecimal amount) {
        Adjustment {
            text(code, 64);
            amount = exactMoney(amount);
        }
    }

    private static List<Adjustment> checkedAdjustments(List<Adjustment> values) {
        var copy = List.copyOf(values);
        if (copy.size() > 64) {
            throw new IllegalArgumentException("Too many quote adjustments");
        }
        var codes = new HashSet<String>();
        for (var adjustment : copy) {
            if (!codes.add(adjustment.code())) {
                throw new IllegalArgumentException("Duplicate quote adjustment");
            }
        }
        return copy;
    }

    private static BigDecimal total(List<Line> lines, List<Adjustment> adjustments) {
        return lines.stream().map(Line::total).reduce(sumAdjustments(adjustments), BigDecimal::add);
    }

    private static BigDecimal sumAdjustments(List<Adjustment> adjustments) {
        return adjustments.stream().map(Adjustment::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal payable(BigDecimal amount) {
        var exact = exactMoney(amount);
        if (exact.signum() < 0) {
            throw new IllegalArgumentException("Negative payable quote amount");
        }
        return exact;
    }

    private static BigDecimal exactMoney(BigDecimal amount) {
        Objects.requireNonNull(amount, "Missing quote amount");
        var stripped = amount.stripTrailingZeros();
        if (stripped.scale() > 2 || (long) stripped.precision() - stripped.scale() > 16) {
            throw new IllegalArgumentException("Quote amount cannot be represented in Order and Payment");
        }
        return stripped.setScale(2, RoundingMode.UNNECESSARY);
    }

    private static void text(String value, int maxLength) {
        if (value == null || value.isBlank() || !value.equals(value.strip()) || value.length() > maxLength) {
            throw new IllegalArgumentException("Invalid quote reference");
        }
    }
}
