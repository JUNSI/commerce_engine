package com.deepcommerce.paywechatadapter.adapter;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * WeChat Pay webhook callback endpoint.
 * Verifies the callback signature and timestamp/nonce before recording audit or acknowledging.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/callbacks/wechat")
public class WechatPayCallbackController {

    private final MessageAuditRepository auditRepository;
    private final ObjectMapper objectMapper;

    @Value("${adapter.wechat.callback-secret:${adapter.wechat.api-v3-key:}}")
    private String callbackSecret;

    @Value("${adapter.wechat.callback-tolerance-seconds:300}")
    private long toleranceSeconds = 300;

    private final ConcurrentMap<String, Long> seenNonces = new ConcurrentHashMap<>();

    @PostMapping("/notify")
    @SneakyThrows
    public ResponseEntity<String> handleNotify(
            @RequestBody String body,
            @RequestHeader(value = "Wechatpay-Signature", required = false) String signature,
            @RequestHeader(value = "Wechatpay-Serial", required = false) String serial,
            @RequestHeader(value = "Wechatpay-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "Wechatpay-Nonce", required = false) String nonce) {

        log.info("WeChat Pay callback received, serial={}", serial);

        boolean hasConfig = callbackSecret != null && !callbackSecret.isBlank();
        boolean verified = hasConfig && verifySignature(body, signature, timestamp, nonce);
        if (!verified) {
            log.warn("WeChat Pay callback rejected: signature/config/timestamp/nonce verification failed");
            saveAudit(body, "REJECTED");
            HttpStatus status = hasConfig ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN;
            return ResponseEntity.status(status)
                .body("{\"code\":\"FAIL\",\"message\":\"Invalid callback signature\"}");
        }

        Map<String, Object> payload = objectMapper.readValue(body, Map.class);
        String outTradeNo = (String) payload.getOrDefault("out_trade_no", "UNKNOWN");

        MessageAudit audit = saveAudit(body, "SUCCESS");
        audit.setBizKey(outTradeNo);
        auditRepository.save(audit);

        // Return 200 only after successful verification
        return ResponseEntity.ok("{\"code\":\"SUCCESS\",\"message\":\"OK\"}");
    }

    private boolean verifySignature(String body, String signature, String timestamp, String nonce) {
        if (body == null || signature == null || signature.isBlank()
                || timestamp == null || timestamp.isBlank() || nonce == null || nonce.isBlank()) {
            return false;
        }
        long timestampSeconds;
        try {
            timestampSeconds = Long.parseLong(timestamp.trim());
            if (timestampSeconds > 10_000_000_000L) {
                timestampSeconds = timestampSeconds / 1000L;
            }
        } catch (NumberFormatException e) {
            return false;
        }
        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - timestampSeconds) > toleranceSeconds) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(callbackSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String canonical = "wechat\n" + timestamp.trim() + "\n" + nonce.trim() + "\n" + body;
            String expected = HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
            String provided = signature.trim();
            if (provided.regionMatches(true, 0, "sha256=", 0, "sha256=".length())) {
                provided = provided.substring("sha256=".length());
            }
            if (!MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    provided.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8))) {
                return false;
            }
        } catch (Exception e) {
            return false;
        }
        String replayKey = "wechat:" + nonce.trim();
        synchronized (seenNonces) {
            seenNonces.entrySet().removeIf(entry -> entry.getValue() < now);
            Long existing = seenNonces.get(replayKey);
            if (existing != null && existing >= now) {
                return false;
            }
            seenNonces.put(replayKey, now + toleranceSeconds);
        }
        return true;
    }

    @SneakyThrows
    private MessageAudit saveAudit(String body, String status) {
        MessageAudit audit = new MessageAudit();
        audit.setVendor("wechat");
        audit.setDirection("IN");
        audit.setBizKey("UNKNOWN");
        audit.setOperation("payment_notify");
        audit.setPayload(body);
        audit.setStatus(status);
        audit.setCreatedAt(java.time.LocalDateTime.now());
        return auditRepository.save(audit);
    }
}
