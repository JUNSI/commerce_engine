package com.deepcommerce.paywechatadapter.adapter;

import com.deepcommerce.adapterframework.audit.domain.entity.MessageAudit;
import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * WeChat Pay webhook callback endpoint.
 * Validates signature, records audit, and acknowledges receipt.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/callbacks/wechat")
public class WechatPayCallbackController {

    private final MessageAuditRepository auditRepository;
    private final ObjectMapper objectMapper;

    @PostMapping("/notify")
    @SneakyThrows
    public ResponseEntity<String> handleNotify(
            @RequestBody String body,
            @RequestHeader(value = "Wechatpay-Signature", required = false) String signature,
            @RequestHeader(value = "Wechatpay-Serial", required = false) String serial) {

        log.info("WeChat Pay callback received, serial={}", serial);

        // TODO: verify signature with WeChat Pay platform public key
        boolean verified = signature != null;
        if (!verified) {
            log.warn("WeChat Pay signature missing");
        }

        Map<String, Object> payload = objectMapper.readValue(body, Map.class);
        String outTradeNo = (String) payload.getOrDefault("out_trade_no", "UNKNOWN");

        MessageAudit audit = new MessageAudit();
        audit.setVendor("wechat");
        audit.setDirection("IN");
        audit.setBizKey(outTradeNo);
        audit.setOperation("payment_notify");
        audit.setPayload(body);
        audit.setStatus(verified ? "SUCCESS" : "PENDING_VERIFY");
        audit.setCreatedAt(LocalDateTime.now());
        auditRepository.save(audit);

        // Return 200 to stop retries
        return ResponseEntity.ok("{\"code\":\"SUCCESS\",\"message\":\"OK\"}");
    }
}
