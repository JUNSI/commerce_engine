package com.deepcommerce.adminbff.application;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

/**
 * Consul service management for traffic isolation.
 */
@Slf4j
@Service
public class ConsulManagementService {

    @Value("${spring.cloud.consul.host:localhost}")
    private String consulHost;

    @Value("${spring.cloud.consul.port:8500}")
    private int consulPort;

    private final RestTemplate restTemplate = new RestTemplate();

    /**
     * Deregister a service from Consul (traffic isolation).
     */
    public boolean deregisterService(String serviceName) {
        try {
            String url = String.format("http://%s:%d/v1/agent/service/deregister/%s", consulHost, consulPort, serviceName);
            restTemplate.put(url, null);
            log.info("Deregistered service {} from Consul", serviceName);
            return true;
        } catch (Exception e) {
            log.error("Failed to deregister service {} from Consul", serviceName, e);
            throw new RuntimeException("Failed to deregister from Consul: " + e.getMessage(), e);
        }
    }

    /**
     * Re-register a service to Consul (restore traffic).
     */
    public boolean reregisterService(String serviceName) {
        // Consul 服务的重新注册通常由服务自身完成（通过 Spring Cloud Consul 的 heartbeat）
        // 这里仅做日志记录，实际恢复需要重启服务或等待心跳恢复
        log.info("Service {} will re-register automatically via Spring Cloud Consul heartbeat", serviceName);
        return true;
    }
}
