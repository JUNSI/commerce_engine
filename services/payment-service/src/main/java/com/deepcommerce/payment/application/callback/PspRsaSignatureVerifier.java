package com.deepcommerce.payment.application.callback;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Real PSP RSA signature verification for WeChat Pay API v3 and Alipay RSA2 notifications.
 *
 * <p>These verifiers are used when the corresponding PSP public key is configured; local
 * HMAC verification remains available for simulator/Postman testing.</p>
 */
public final class PspRsaSignatureVerifier {

    private PspRsaSignatureVerifier() {
    }

    /**
     * WeChat Pay API v3 callback signature: SHA256withRSA over
     * {@code timestamp + "\n" + nonce + "\n" + body + "\n"}, signature is Base64.
     */
    public static boolean verifyWechatV3(String publicKeyPem, String timestamp, String nonce,
                                         String body, String signatureBase64) {
        if (isBlank(publicKeyPem) || isBlank(timestamp) || isBlank(nonce) || body == null || isBlank(signatureBase64)) {
            return false;
        }
        String message = timestamp + "\n" + nonce + "\n" + body + "\n";
        return verifySha256Rsa(publicKeyPem, message.getBytes(StandardCharsets.UTF_8), signatureBase64);
    }

    /**
     * Alipay asynchronous notification signature: RSA2 (SHA256withRSA) over sorted
     * {@code k=v&...} excluding {@code sign}/{@code sign_type} for form payloads, or over the
     * raw payload when a JSON body + signature header is supplied.
     */
    public static boolean verifyAlipayNotify(String publicKeyPem, String payload, String signatureBase64) {
        if (isBlank(publicKeyPem) || payload == null || isBlank(signatureBase64)) {
            return false;
        }
        byte[] content;
        String trimmed = payload.trim();
        if (trimmed.startsWith("{")) {
            content = payload.getBytes(StandardCharsets.UTF_8);
        } else {
            content = canonicalAlipayForm(payload).getBytes(StandardCharsets.UTF_8);
        }
        return verifySha256Rsa(publicKeyPem, content, signatureBase64);
    }

    public static String canonicalAlipayForm(String formPayload) {
        Map<String, String> params = new TreeMap<>();
        for (String pair : formPayload.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int idx = pair.indexOf('=');
            String key = idx >= 0 ? pair.substring(0, idx) : pair;
            String value = idx >= 0 ? pair.substring(idx + 1) : "";
            String decodedKey = URLDecoder.decode(key, StandardCharsets.UTF_8);
            String decodedValue = URLDecoder.decode(value, StandardCharsets.UTF_8);
            if ("sign".equals(decodedKey) || "sign_type".equals(decodedKey) || decodedValue.isBlank()) {
                continue;
            }
            params.put(decodedKey, decodedValue);
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            parts.add(entry.getKey() + "=" + entry.getValue());
        }
        return String.join("&", parts);
    }

    public static boolean verifySha256Rsa(String publicKeyPem, byte[] content, String signatureBase64) {
        try {
            PublicKey publicKey = parsePublicKey(publicKeyPem);
            byte[] signatureBytes = Base64.getMimeDecoder().decode(signatureBase64.trim());
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(publicKey);
            signature.update(content);
            return signature.verify(signatureBytes);
        } catch (Exception e) {
            return false;
        }
    }

    public static PublicKey parsePublicKey(String keyMaterial) throws Exception {
        String value = keyMaterial.trim();
        if (value.startsWith("file:")) {
            value = Files.readString(Path.of(value.substring("file:".length()))).trim();
        } else if (!value.contains("-----BEGIN") && Files.exists(Path.of(value))) {
            value = Files.readString(Path.of(value)).trim();
        }
        if (value.contains("-----BEGIN")) {
            value = value.replaceAll("-----BEGIN [A-Z ]+-----", "")
                .replaceAll("-----END [A-Z ]+-----", "")
                .replaceAll("\\s", "");
        }
        byte[] der = Base64.getDecoder().decode(value);
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
