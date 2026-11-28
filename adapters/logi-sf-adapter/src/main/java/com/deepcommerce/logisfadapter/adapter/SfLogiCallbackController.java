package com.deepcommerce.logisfadapter.adapter;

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
 * SF Express webhook callback endpoint for logistics tracking updates.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/callbacks/sf")
public class SfLogiCallbackController {

    private final MessageAuditRepository auditRepository;
    private final ObjectMapper objectMapper;

    @PostMapping("/route")
    @SneakyThrows
    public ResponseEntity<String> handleRoute(
            @RequestBody String body,
            @RequestHeader(value = "X-SF-Sign", required = false) String signature) {

        log.info("SF route callback received");

        // TODO: verify signature with SF public key
        boolean verified = signature != null;

        Map<String, Object> payload = objectMapper.readValue(body, Map.class);
        String waybillNo = (String) payload.getOrDefault("waybillNo", "UNKNOWN");

        MessageAudit audit = new MessageAudit();
        audit.setVendor("sf");
        audit.setDirection("IN");
        audit.setBizKey(waybillNo);
        audit.setOperation("route_update");
        audit.setPayload(body);
        audit.setStatus(verified ? "SUCCESS" : "PENDING_VERIFY");
        audit.setCreatedAt(LocalDateTime.now());
        auditRepository.save(audit);

        return ResponseEntity.ok("{\"code\":\"0\",\"msg\":\"success\"}");
    }
}
