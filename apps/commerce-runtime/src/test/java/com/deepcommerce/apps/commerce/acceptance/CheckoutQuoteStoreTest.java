package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.CommerceRuntimeApplication;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(classes = {CommerceRuntimeApplication.class, QuoteFixture.Trust.class},
        properties = {"spring.config.name=commerce-runtime", "spring.main.web-application-type=servlet"})
@ActiveProfiles("commerce-api")
@Transactional
class CheckoutQuoteStoreTest extends QuoteFixture {
    @BeforeEach void prepareCheckout() throws Exception {
        split();
    }

    @Test void exactDecimalsSurviveMySqlJsonAndRevalidation() {
        var expected = fixture(Instant.now().plusSeconds(300));
        var id = quotes.capture(cart, expected);
        var result = quotes.resolve(order, 12, id);
        assertThat(result).isEqualTo(expected);
        assertThat(result.total()).isEqualByComparingTo("8000000000000000.23");
    }

    @Test void expiredCaptureLeavesCheckoutUntouched() {
        assertThatThrownBy(() -> quotes.capture(cart, fixture(Instant.EPOCH)))
                .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM checkout_quote_snapshot WHERE cart_id=12", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT line_status FROM cart_items WHERE id=22", String.class)).isEqualTo("Open");
    }

    @Test void sameScopeDifferentCustomerCannotRedeem() throws Exception {
        var id = capture();
        var other = identities.authorizeWrite(token("Rene"), SCOPE.tenantId(), Kind.CUSTOMER, WriteOperation.ORDER_WRITE, SCOPE);
        assertThatThrownBy(() -> quotes.resolve(other, 12, id))
                .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND));
    }

    @Test void cartGrantIsNotAnOrderGrant() {
        var id = capture();
        assertThatThrownBy(() -> quotes.resolve(cart, 12, id))
                .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
    }

    @Test void changedTotalCannotBeRead() {
        var id = capture();
        jdbc.update("UPDATE checkout_quote_snapshot SET total_amount=1 WHERE quote_id=?", id.toString());
        assertThatThrownBy(() -> quotes.resolve(order, 12, id)).isInstanceOf(IllegalStateException.class);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "UPDATE carts SET version=1 WHERE id=12",
            "UPDATE cart_items SET version=1 WHERE id=22",
            "UPDATE cart_items SET qty=1 WHERE id=22",
            "UPDATE cart_items SET sku_id='SKU' WHERE id=22",
            "UPDATE cart_ownership SET tenant_id='tenant-A' WHERE cart_id=11",
            "UPDATE checkout_cart_lineage SET quantity=1 WHERE checkout_line_id=22",
            "DELETE FROM checkout_cart_lineage WHERE checkout_line_id=22",
            "UPDATE checkout_quote_snapshot SET created_at='2020-01-01',expires_at='2020-01-02' WHERE cart_id=12"})
    void changedCheckoutNeedsFreshQuote(String mutation) {
        var id = capture();
        assertThat(jdbc.update(mutation)).isOne();
        assertThatThrownBy(() -> quotes.resolve(order, 12, id))
                .isInstanceOfSatisfying(DcException.class, e -> assertThat(e.getErrorCode()).isEqualTo(DcErrorCode.CHECKOUT_REQUOTE_REQUIRED));
    }
}
