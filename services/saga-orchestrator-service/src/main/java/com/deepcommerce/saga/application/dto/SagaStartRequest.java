package com.deepcommerce.saga.application.dto;

import lombok.Data;

import java.util.Map;

@Data
public class SagaStartRequest {
    private String type;
    private Map<String, Object> payload;
    private boolean dryRun = false;
}
