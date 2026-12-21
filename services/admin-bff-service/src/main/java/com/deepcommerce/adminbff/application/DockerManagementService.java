package com.deepcommerce.adminbff.application;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.zerodep.ZerodepDockerHttpClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Docker container management for one-click operations.
 * Requires /var/run/docker.sock mounted into the container.
 */
@Slf4j
@Service
public class DockerManagementService {

    @Value("${docker.host:unix:///var/run/docker.sock}")
    private String dockerHost;

    @Value("${ce.admin.ops-control.enabled:false}")
    private boolean opsControlEnabled;

    private DockerClient dockerClient;

    @PostConstruct
    public void init() {
        if (!opsControlEnabled) {
            log.info("Container ops control is disabled (set ce.admin.ops-control.enabled=true to enable in local/dev only)");
            return;
        }
        try {
            DefaultDockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder()
                    .withDockerHost(dockerHost)
                    .build();
            ZerodepDockerHttpClient httpClient = new ZerodepDockerHttpClient.Builder()
                    .dockerHost(config.getDockerHost())
                    .sslConfig(config.getSSLConfig())
                    .maxConnections(100)
                    .connectionTimeout(Duration.ofSeconds(30))
                    .responseTimeout(Duration.ofSeconds(45))
                    .build();
            this.dockerClient = DockerClientImpl.getInstance(config, httpClient);
            dockerClient.pingCmd().exec();
            log.info("Docker client initialized successfully via {}", dockerHost);
        } catch (Exception e) {
            log.warn("Docker client initialization failed (docker.sock may not be mounted): {}", e.getMessage());
        }
    }

    private void requireOpsControlEnabled() {
        if (!opsControlEnabled) {
            throw new com.deepcommerce.platform.error.DcException(
                com.deepcommerce.platform.error.DcErrorCode.FORBIDDEN,
                "Container ops control is disabled in this environment");
        }
    }

    public boolean restartContainer(String serviceName) {
        requireOpsControlEnabled();
        if (dockerClient == null) {
            throw new IllegalStateException("Docker client not available");
        }
        String containerName = resolveContainerName(serviceName);
        try {
            List<Container> containers = dockerClient.listContainersCmd()
                    .withShowAll(true)
                    .withNameFilter(List.of(containerName))
                    .exec();
            Optional<Container> target = containers.stream()
                    .filter(c -> c.getNames() != null && List.of(c.getNames()).contains("/" + containerName))
                    .findFirst();
            if (target.isEmpty()) {
                log.warn("Container not found for service: {} (tried {})", serviceName, containerName);
                return false;
            }
            String containerId = target.get().getId();
            dockerClient.restartContainerCmd(containerId).exec();
            log.info("Restarted container {} for service {}", containerId.substring(0, 12), serviceName);
            return true;
        } catch (Exception e) {
            log.error("Failed to restart container for service: {}", serviceName, e);
            throw new RuntimeException("Failed to restart container: " + e.getMessage(), e);
        }
    }

    public boolean stopContainer(String serviceName) {
        requireOpsControlEnabled();
        if (dockerClient == null) {
            throw new IllegalStateException("Docker client not available");
        }
        String containerName = resolveContainerName(serviceName);
        try {
            List<Container> containers = dockerClient.listContainersCmd()
                    .withShowAll(true)
                    .withNameFilter(List.of(containerName))
                    .exec();
            Optional<Container> target = containers.stream()
                    .filter(c -> c.getNames() != null && List.of(c.getNames()).contains("/" + containerName))
                    .findFirst();
            if (target.isEmpty()) {
                return false;
            }
            dockerClient.stopContainerCmd(target.get().getId()).exec();
            log.info("Stopped container for service {}", serviceName);
            return true;
        } catch (Exception e) {
            log.error("Failed to stop container for service: {}", serviceName, e);
            throw new RuntimeException("Failed to stop container: " + e.getMessage(), e);
        }
    }

    public boolean startContainer(String serviceName) {
        requireOpsControlEnabled();
        if (dockerClient == null) {
            throw new IllegalStateException("Docker client not available");
        }
        String containerName = resolveContainerName(serviceName);
        try {
            List<Container> containers = dockerClient.listContainersCmd()
                    .withShowAll(true)
                    .withNameFilter(List.of(containerName))
                    .exec();
            Optional<Container> target = containers.stream()
                    .filter(c -> c.getNames() != null && List.of(c.getNames()).contains("/" + containerName))
                    .findFirst();
            if (target.isEmpty()) {
                return false;
            }
            dockerClient.startContainerCmd(target.get().getId()).exec();
            log.info("Started container for service {}", serviceName);
            return true;
        } catch (Exception e) {
            log.error("Failed to start container for service: {}", serviceName, e);
            throw new RuntimeException("Failed to start container: " + e.getMessage(), e);
        }
    }

    public boolean isDockerAvailable() {
        if (!opsControlEnabled || dockerClient == null) return false;
        try {
            dockerClient.pingCmd().exec();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Map service short name to Docker container name.
     * e.g. "order" -> "ce-order-service", "admin-bff" -> "ce-admin-bff-service"
     */
    private String resolveContainerName(String serviceName) {
        String normalized = serviceName.toLowerCase().replaceAll("[^a-z0-9-]", "");
        if (normalized.endsWith("-service") || normalized.endsWith("-adapter") || normalized.endsWith("-bff")) {
            return "ce-" + normalized;
        }
        return "ce-" + normalized + "-service";
    }
}
