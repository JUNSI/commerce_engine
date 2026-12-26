package com.deepcommerce.payment.application.callback;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentCallbackVerifierTest {

    private static final String WECHAT_SECRET = "wechat-test-secret";

    private final PaymentCallbackVerifier verifier =
        new PaymentCallbackVerifier(true, 300, WECHAT_SECRET, "", "", "");

    @Test
    void shouldAcceptValidSignature() {
        String payload = "{\"out_trade_no\":\"PMT001\",\"trade_state\":\"SUCCESS\"}";
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = "nonce-valid-1";
        String signature = sign("wechat", timestamp, nonce, payload, WECHAT_SECRET);

        PaymentCallbackVerifier.VerifiedCallback verified = verifier.verify("wechat-pay", payload,
            Map.of("Wechatpay-Signature", signature,
                   "Wechatpay-Timestamp", timestamp,
                   "Wechatpay-Nonce", nonce));

        assertThat(verified.provider()).isEqualTo("wechat");
        assertThat(verified.payload()).isEqualTo(payload);
        assertThat(verified.payloadHash()).isEqualTo(PaymentCallbackVerifier.sha256(payload));
    }

    @Test
    void shouldAcceptSignatureWithSha256PrefixAndCaseInsensitiveHeaders() {
        String payload = "{\"out_trade_no\":\"PMT001\"}";
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = "nonce-prefix-1";
        String signature = "sha256=" + sign("wechat", timestamp, nonce, payload, WECHAT_SECRET);

        PaymentCallbackVerifier.VerifiedCallback verified = verifier.verify("wechat", payload,
            Map.of("wechatpay-signature", signature.toUpperCase(),
                   "wechatpay-timestamp", timestamp,
                   "wechatpay-nonce", nonce));

        assertThat(verified.provider()).isEqualTo("wechat");
    }

    @Test
    void shouldRejectInvalidSignature() {
        String payload = "{\"out_trade_no\":\"PMT001\",\"trade_state\":\"SUCCESS\"}";
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = "nonce-invalid-1";
        String signature = sign("wechat", timestamp, nonce, payload, "wrong-secret");

        assertThatThrownBy(() -> verifier.verify("wechat", payload,
                Map.of("Wechatpay-Signature", signature,
                       "Wechatpay-Timestamp", timestamp,
                       "Wechatpay-Nonce", nonce)))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("Invalid callback signature")
            .satisfies(e -> assertThat(((DcException) e).getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
    }

    @Test
    void shouldRejectMissingSignature() {
        String payload = "{\"out_trade_no\":\"PMT001\"}";
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = "nonce-missing-1";

        assertThatThrownBy(() -> verifier.verify("wechat", payload,
                Map.of("Wechatpay-Timestamp", timestamp, "Wechatpay-Nonce", nonce)))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("Missing callback signature")
            .satisfies(e -> assertThat(((DcException) e).getErrorCode()).isEqualTo(DcErrorCode.INVALID_REQUEST));
    }

    @Test
    void shouldRejectWhenSecretIsMissing() {
        PaymentCallbackVerifier unconfigured =
            new PaymentCallbackVerifier(true, 300, "", "", "", "");
        String payload = "{\"out_trade_no\":\"PMT001\"}";
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = "nonce-secret-1";
        String signature = sign("alipay", timestamp, nonce, payload, "any");

        assertThatThrownBy(() -> unconfigured.verify("alipay", payload,
                Map.of("X-Signature", signature, "X-Timestamp", timestamp, "X-Nonce", nonce)))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("not configured")
            .satisfies(e -> assertThat(((DcException) e).getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
    }

    @Test
    void shouldRejectExpiredTimestamp() {
        String payload = "{\"out_trade_no\":\"PMT001\"}";
        String timestamp = String.valueOf(Instant.now().minusSeconds(600).getEpochSecond());
        String nonce = "nonce-expired-1";
        String signature = sign("wechat", timestamp, nonce, payload, WECHAT_SECRET);

        assertThatThrownBy(() -> verifier.verify("wechat", payload,
                Map.of("Wechatpay-Signature", signature,
                       "Wechatpay-Timestamp", timestamp,
                       "Wechatpay-Nonce", nonce)))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("outside the allowed window")
            .satisfies(e -> assertThat(((DcException) e).getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
    }

    @Test
    void shouldRejectReplayedNonce() {
        String payload = "{\"out_trade_no\":\"PMT001\"}";
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = "nonce-replay-1";
        String signature = sign("wechat", timestamp, nonce, payload, WECHAT_SECRET);
        Map<String, String> headers = Map.of(
            "Wechatpay-Signature", signature,
            "Wechatpay-Timestamp", timestamp,
            "Wechatpay-Nonce", nonce);

        assertThat(verifier.verify("wechat", payload, headers)).isNotNull();
        assertThatThrownBy(() -> verifier.verify("wechat", payload, headers))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("replay")
            .satisfies(e -> assertThat(((DcException) e).getErrorCode()).isEqualTo(DcErrorCode.FORBIDDEN));
    }

    @Test
    void shouldRejectInvalidJsonIsLeftToChannelParsingAfterVerification() {
        PaymentCallbackVerifier disabled =
            new PaymentCallbackVerifier(false, 300, "", "", "", "");
        String payload = "not-json";
        PaymentCallbackVerifier.VerifiedCallback verified =
            disabled.verify("alipay", payload, Map.of());

        assertThat(verified.provider()).isEqualTo("alipay");
        assertThat(verified.payloadHash()).isEqualTo(PaymentCallbackVerifier.sha256(payload));
    }

    private static String sign(String provider, String timestamp, String nonce,
                               String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String canonical = provider + "\n" + timestamp + "\n" + nonce + "\n" + payload;
            return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
