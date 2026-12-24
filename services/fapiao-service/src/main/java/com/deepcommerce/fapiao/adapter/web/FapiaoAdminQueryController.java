package com.deepcommerce.fapiao.adapter.web;

import com.deepcommerce.fapiao.application.service.FapiaoService;
import com.deepcommerce.fapiao.domain.entity.Fapiao;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Read-only admin query contract for the platform invoice query page.
 * Invoice issuance is passed through to OMS; this endpoint only exposes local
 * fapiao records by order number or invoice number and performs no writes.
 */
@RestController
@RequestMapping("/admin/api/v1/fapiao")
@RequiredArgsConstructor
public class FapiaoAdminQueryController {

    private final FapiaoService service;

    @GetMapping
    public Result<List<Fapiao>> query(@RequestParam(value = "orderNo", required = false) String orderNo,
                                      @RequestParam(value = "fapiaoNo", required = false) String fapiaoNo) {
        String normalizedOrderNo = trimToNull(orderNo);
        String normalizedFapiaoNo = trimToNull(fapiaoNo);
        if (normalizedOrderNo == null && normalizedFapiaoNo == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "orderNo or fapiaoNo is required");
        }
        if (normalizedFapiaoNo != null) {
            return Result.ok(List.of(service.findByFapiaoNo(normalizedFapiaoNo)), TraceContext.getOrCreate());
        }
        return Result.ok(service.findByOrderNo(normalizedOrderNo), TraceContext.getOrCreate());
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
