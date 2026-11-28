package com.deepcommerce.bffwechat.controller;

import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class AggregateController {

    @GetMapping("/products/{id}")
    public Result<Map<String, Object>> getProduct(@PathVariable String id) {
        return Result.ok(Map.of("id", id, "source", "bff-wechat"), TraceContext.getOrCreate());
    }

    @GetMapping("/orders/{id}")
    public Result<Map<String, Object>> getOrder(@PathVariable String id) {
        return Result.ok(Map.of("id", id, "source", "bff-wechat"), TraceContext.getOrCreate());
    }
}
