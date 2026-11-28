package com.deepcommerce.customer.application.dto;

import java.util.List;
import java.util.Map;

public record ProfileDto(
    String customerId,
    String name,
    String phone,
    String tier,
    List<String> tags,
    String gender,
    String preferredLanguage,
    List<Map<String, Object>> consents,
    List<Map<String, Object>> addresses,
    List<Map<String, Object>> socialBindings
) {}
