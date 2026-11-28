package com.deepcommerce.omsbaisonadapter.adapter;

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
 * Baison OMS webhook callback endpoint for order status updates.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/callbacks/baison")
public class BaisonOmsCallbackController {

    private final MessageAuditRepository auditRepository;
    private final ObjectMapper objectMapper;

    @PostMapping("/status")
    @SneakyThrows
    public ResponseEntity<String> handleStatus(
            @RequestBody String body,
            @RequestHeader(value = "X-Baison-Sign", required = false) String signature) {

        log.info("Baison status callback received");

        // TODO: verify HMAC signature
        boolean verified = signature != null;

        Map<String, Object> payload = objectMapper.readValue(body, Map.class);
        String orderNo = (String) payload.getOrDefault("orderNo", "UNKNOWN");

        MessageAudit audit = new MessageAudit();
        audit.setVendor("baison");
        audit.setDirection("IN");
        audit.setBizKey(orderNo);
        audit.setOperation("status_update");
        audit.setPayload(body);
        audit.setStatus(verified ? "SUCCESS" : "PENDING_VERIFY");
        audit.setCreatedAt(LocalDateTime.now());
        auditRepository.save(audit);

        return ResponseEntity.ok("{\"code\":\"0\",\"msg\":\"success\"}");
    }
}
