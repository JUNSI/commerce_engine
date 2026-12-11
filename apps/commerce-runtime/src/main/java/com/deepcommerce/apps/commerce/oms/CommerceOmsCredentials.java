package com.deepcommerce.apps.commerce.oms;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * OMS integration credentials configuration.
 */
@Data
@Component
@ConfigurationProperties(prefix = "ce.oms")
public class CommerceOmsCredentials {
    private String baseUrl;
    private String apiKey;
    private String apiSecret;
    private int timeoutMillis = 30000;
}
