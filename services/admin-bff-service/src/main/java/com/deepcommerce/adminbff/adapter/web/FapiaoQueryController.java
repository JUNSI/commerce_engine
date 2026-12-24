package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Read-only platform invoice query facade. Invoice issuance is passed through to OMS;
 * the platform keeps this read-only query page over local fapiao records. It never
 * mutates invoice state and never fabricates invoice data when the fapiao service is
 * unavailable (fail-closed 503).
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1/fapiao")
@RequiredArgsConstructor
public class FapiaoQueryController {

    private final WebClient.Builder webClientBuilder;

    @Value("${service.fapiao.url:http://fapiao-service:8092}")
    private String fapiaoServiceUrl;

    @Value("${ce.admin.fapiao.query-timeout-ms:3000}")
    private long queryTimeoutMs;

    @RequirePermission("oc:order:view")
    @GetMapping
    public Result<List<Map<String, Object>>> query(
            @RequestParam(value = "orderNo", required = false) String orderNo,
            @RequestParam(value = "fapiaoNo", required = false) String fapiaoNo) {
        String normalizedOrderNo = trimToNull(orderNo);
        String normalizedFapiaoNo = trimToNull(fapiaoNo);
        if (normalizedOrderNo == null && normalizedFapiaoNo == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "orderNo or fapiaoNo is required");
        }
        java.net.URI url = UriComponentsBuilder.fromHttpUrl(trimTrailingSlash(fapiaoServiceUrl))
                .path("/admin/api/v1/fapiao")
                .queryParam(normalizedFapiaoNo != null ? "fapiaoNo" : "orderNo",
                        normalizedFapiaoNo != null ? normalizedFapiaoNo : normalizedOrderNo)
                .build()
                .encode()
                .toUri();
        try {
            Map<?, ?> response = webClientBuilder.build()
                    .get()
                    .uri(url)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block(Duration.ofMillis(Math.max(250L, queryTimeoutMs)));
            return Result.ok(extractRows(response), TraceContext.getOrCreate());
        } catch (WebClientResponseException.NotFound e) {
            return Result.ok(List.of(), TraceContext.getOrCreate());
        } catch (WebClientResponseException e) {
            log.warn("Fapiao query failed with HTTP {} for {}: {}",
                    e.getStatusCode().value(), normalizedFapiaoNo != null ? "fapiaoNo" : "orderNo", e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Fapiao service unavailable");
        } catch (Exception e) {
            log.warn("Fapiao query failed for {}: {}",
                    normalizedFapiaoNo != null ? "fapiaoNo" : "orderNo", e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Fapiao service unavailable");
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> extractRows(Map<?, ?> response) {
        if (response == null) return List.of();
        Object data = response.get("data");
        if (data instanceof List<?> list) {
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) rows.add((Map<String, Object>) map);
            }
            return rows;
        }
        if (data instanceof Map<?, ?> map) {
            return List.of((Map<String, Object>) map);
        }
        return List.of();
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String trimTrailingSlash(String value) {
        if (value == null) return "";
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == '/') end--;
        return value.substring(0, end);
    }
}
