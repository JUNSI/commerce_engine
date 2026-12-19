package com.deepcommerce.adminbff.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.WebClient;

import jakarta.servlet.http.HttpServletRequest;

@Configuration
public class WebClientConfig {

    private static final String[] FORWARD_HEADERS = {
        "Authorization",
        "X-CE-Tenant-Id",
        "X-CE-Maison-Id",
        "X-CE-Market-Id",
        "X-CE-Selling-Entity-Id",
        "X-CE-Customer-Id",
        "X-CE-Session-Id",
        "X-CE-Workspace-Id",
        "X-Request-Id",
        "traceparent"
    };

    @Bean
    public WebClient.Builder webClientBuilder() {
        return WebClient.builder().filter((request, next) -> {
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            HttpServletRequest incoming = attrs == null ? null : attrs.getRequest();
            if (incoming == null) {
                return next.exchange(request);
            }
            ClientRequest.Builder forwarded = ClientRequest.from(request);
            for (String header : FORWARD_HEADERS) {
                String value = incoming.getHeader(header);
                if (value != null && !value.isBlank()) {
                    forwarded.header(header, value);
                }
            }
            return next.exchange(forwarded.build());
        });
    }
}
