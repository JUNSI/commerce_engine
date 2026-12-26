package com.deepcommerce.payment.application.callback;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PspRsaSignatureVerifierTest {

    private static KeyPair keyPair;
    private static String publicKeyBase64;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
        publicKeyBase64 = Base64.getEncoder().encodeToString(iii(keyPair.getPublic().getEncoded()));
    }

    private static byte[] iii(byte[] input) {
        return input;
    }

    private static String sign(byte[] content) throws Exception {
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(keyPair.getPrivate());
        signature.update(content);
        return Base64.getEncoder().encodeToString(signature.sign());
    }

    @Test
    void verifiesWechatV3Signature() throws Exception {
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = "v3-nonce";
        String body = "{\"out_trade_no\":\"PMT001\",\"trade_state\":\"SUCCESS\"}";
        String msg = timestamp + "\n" + nonce + "\n" + body + "\n";
        String sig = sign(msg.getBytes(StandardCharsets.UTF_8));

        assertTrue(PspRsaSignatureVerifier.verifyWechatV3(publicKeyBase64, timestamp, nonce, body, sig));
        assertFalse(PspRsaSignatureVerifier.verifyWechatV3(publicKeyBase64, timestamp, nonce, body + " ", sig));
    }

    @Test
    void verifiesAlipayFormNotification() throws Exception {
        String form = "out_trade_no=PMT001&trade_status=TRADE_SUCCESS&total_amount=10.00&sign_type=RSA2&sign=ignored";
        String canonical = PspRsaSignatureVerifier.canonicalAlipayForm(form);
        assertEquals("out_trade_no=PMT001&total_amount=10.00&trade_status=TRADE_SUCCESS", canonical);
        String sig = sign(canonical.getBytes(StandardCharsets.UTF_8));

        assertTrue(PspRsaSignatureVerifier.verifyAlipayNotify(publicKeyBase64, form, sig));
        assertFalse(PspRsaSignatureVerifier.verifyAlipayNotify(publicKeyBase64, form + "&extra=1", sig));
    }

    @Test
    void callbackVerifierUsesRsaWhenPublicKeyConfigured() throws Exception {
        PaymentCallbackVerifier verifier = new PaymentCallbackVerifier(true, 300, "", "", "", "");
        ReflectionTestUtils.setField(verifier, "wechatPlatformPublicKey", publicKeyBase64);

        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = "wechat-rsa-nonce-1";
        String body = "{\"out_trade_no\":\"PMT001\",\"trade_state\":\"SUCCESS\"}";
        String sig = sign((timestamp + "\n" + nonce + "\n" + body + "\n").getBytes(StandardCharsets.UTF_8));

        var verified = verifier.verify("wechat-pay", body, Map.of(
            "Wechatpay-Timestamp", timestamp,
            "Wechatpay-Nonce", nonce,
            "Wechatpay-Signature", sig));
        assertEquals("wechat", verified.provider());
        assertEquals(body, verified.payload());

        String badSig = sign(("tampered").getBytes(StandardCharsets.UTF_8));
        assertThrows(RuntimeException.class, () -> verifier.verify("wechat-pay", body, Map.of(
            "Wechatpay-Timestamp", timestamp,
            "Wechatpay-Nonce", "another-nonce",
            "Wechatpay-Signature", badSig)));
    }
}
