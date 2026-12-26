package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.acceptance.QuoteSnapshot.Adjustment;
import com.deepcommerce.apps.commerce.acceptance.QuoteSnapshot.Line;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class QuoteSnapshotTest {
    @Test
    void copiesTheQuoteBreakdownAndAddsExactRoundedAmounts() {
        var components = new ArrayList<>(List.of(new Adjustment("discount", new BigDecimal("-3.25"))));
        var lines = new ArrayList<>(List.of(new Line(101, 8, "SKU", 2, new BigDecimal("11.00"), components)));
        var basket = new ArrayList<>(List.of(new Adjustment("shipping", new BigDecimal("5.39"))));
        var quote = snapshot(lines, basket);
        components.clear();
        lines.clear();
        basket.clear();
        assertThat(quote.lines().get(0).total()).isEqualByComparingTo("18.75");
        assertThat(quote.total()).isEqualByComparingTo("24.14");
    }

    @Test
    void refusesSilentRoundingOverflowAndNegativePayableAmounts() {
        assertThatIllegalArgumentException().isThrownBy(() -> line(new BigDecimal("0.001")));
        assertThatIllegalArgumentException().isThrownBy(() -> line(new BigDecimal("9999999999999999.99")));
        assertThatIllegalArgumentException().isThrownBy(() -> line(new BigDecimal("-0.01")));
        assertThatIllegalArgumentException().isThrownBy(() -> snapshot(List.of(line(BigDecimal.ONE)),
                List.of(new Adjustment("discount", new BigDecimal("-2.01")))));
    }

    @Test
    void refusesDuplicateLinesAndDuplicatePriceComponents() {
        var line = line(BigDecimal.ONE);
        assertThatIllegalArgumentException().isThrownBy(() -> snapshot(List.of(line, line), List.of()));
        var discount = new Adjustment("discount", BigDecimal.ONE.negate());
        assertThatIllegalArgumentException().isThrownBy(() -> snapshot(List.of(line), List.of(discount, discount)));
    }

    private static Line line(BigDecimal unit) {
        return new Line(101, 8, "SKU", 2, unit, List.of());
    }

    private static QuoteSnapshot snapshot(List<Line> lines, List<Adjustment> adjustments) {
        return new QuoteSnapshot(11, 5, "CNY", "test-provider", "price-42", RoundingMode.HALF_EVEN,
                Instant.parse("2026-12-11T01:00:00Z"), lines, adjustments);
    }
}
