package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Read-only platform invoice query facade backed by the active integration-runtime
 * fapiao lifecycle store (integration_fapiao_requests). Legacy fapiao-service is no
 * longer required. It never mutates invoice state and never fabricates invoice data
 * when the active runtime is unavailable (fail-closed 503).
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1/fapiao")
@RequiredArgsConstructor
public class FapiaoQueryController {

    private final WebClient.Builder webClientBuilder;

    @Value("${service.integration.url:http://integration-runtime:8080}")
    private String integrationServiceUrl;

    @Value("${ce.admin.fapiao.query-timeout-ms:3000}")
    private long queryTimeoutMs;

    @RequirePermission("oc:order:view")
    @GetMapping
    public Result<List<Map<String, Object>>> query(
            @RequestParam(value = "orderNo", required = false) String orderNo,
            @RequestParam(value = "fapiaoNo", required = false) String fapiaoNo,
            HttpServletRequest request) {
        String normalizedOrderNo = trimToNull(orderNo);
        String normalizedFapiaoNo = trimToNull(fapiaoNo);
        if (normalizedOrderNo == null && normalizedFapiaoNo == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "orderNo or fapiaoNo is required");
        }
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(trimTrailingSlash(integrationServiceUrl))
                .path("/api/v1/integrations/fapiao/requests");
        if (normalizedOrderNo != null) {
            builder.queryParam("orderNo", normalizedOrderNo);
        }
        java.net.URI url = builder.build().encode().toUri();
        try {
            WebClient.RequestHeadersSpec<?> spec = webClientBuilder.build()
                    .get()
                    .uri(url);
            if (request != null) {
                for (String header : new String[]{
                        HttpHeaders.AUTHORIZATION,
                        "X-CE-Tenant-Id", "X-CE-Maison-Id", "X-CE-Market-Id",
                        "X-CE-Selling-Entity-Id", "X-CE-Workspace-Id", "X-CE-Workspace-Type"}) {
                    String value = request.getHeader(header);
                    if (value != null && !value.isBlank()) {
                        spec = spec.header(header, value);
                    }
                }
            }
            Map<?, ?> response = spec.retrieve()
                    .bodyToMono(Map.class)
                    .block(Duration.ofMillis(Math.max(250L, queryTimeoutMs)));
            List<Map<String, Object>> rows = extractRows(response);
            List<Map<String, Object>> mapped = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                Map<String, Object> view = mapFapiao(row);
                if (normalizedFapiaoNo == null || matchesFapiaoNo(view, normalizedFapiaoNo)) {
                    mapped.add(view);
                }
            }
            return Result.ok(mapped, TraceContext.getOrCreate());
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

    private static Map<String, Object> mapFapiao(Map<String, Object> raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", raw.get("id"));
        String providerFapiaoNo = trimToNull(string(raw.get("providerFapiaoNo")));
        String requestNo = trimToNull(string(raw.get("requestNo")));
        out.put("fapiaoNo", providerFapiaoNo != null ? providerFapiaoNo : requestNo);
        out.put("requestNo", requestNo);
        out.put("orderNo", raw.get("orderNo"));
        out.put("type", "fapiao");
        out.put("title", raw.get("title"));
        out.put("amount", raw.get("amount"));
        out.put("currency", raw.get("currency"));
        out.put("status", mapStatus(string(raw.get("status"))));
        out.put("rawStatus", raw.get("status"));
        out.put("issuedAt", raw.get("issuedAt"));
        String serial = trimToNull(string(raw.get("providerReference")));
        out.put("externalSerialNo", serial != null ? serial : providerFapiaoNo);
        out.put("externalPdfUrl", null);
        out.put("provider", raw.get("provider"));
        return out;
    }

    private static String mapStatus(String raw) {
        String status = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        return switch (status) {
            case "APPLIED" -> "PENDING";
            case "ISSUE_FAILED" -> "FAILED";
            case "REISSUED" -> "ISSUED";
            default -> status;
        };
    }

    private static boolean matchesFapiaoNo(Map<String, Object> view, String fapiaoNo) {
        String expected = fapiaoNo.trim().toLowerCase(Locale.ROOT);
        for (String key : new String[]{"fapiaoNo", "requestNo", "externalSerialNo"}) {
            String value = trimToNull(string(view.get(key)));
            if (value != null && value.toLowerCase(Locale.ROOT).equals(expected)) {
                return true;
            }
        }
        return false;
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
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
