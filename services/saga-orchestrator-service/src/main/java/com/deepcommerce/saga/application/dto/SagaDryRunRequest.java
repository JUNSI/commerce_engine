package com.deepcommerce.saga.application.dto;

import lombok.Data;

import java.util.Map;

@Data
public class SagaDryRunRequest {
    private String type;
    private Map<String, Object> payload;
}
