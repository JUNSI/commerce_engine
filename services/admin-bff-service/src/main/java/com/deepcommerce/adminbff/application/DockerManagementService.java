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

    @Value("${ce.admin.docker-management.enabled:false}")
    private boolean enabled;

    private DockerClient dockerClient;

    @PostConstruct
    public void init() {
        if (!enabled) {
            return;
        }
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
        DockerClient client = DockerClientImpl.getInstance(config, httpClient);
        try {
            client.pingCmd().exec();
            dockerClient = client;
        } catch (RuntimeException | LinkageError failure) {
            try {
                client.close();
            } catch (java.io.IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    @jakarta.annotation.PreDestroy
    public void close() throws java.io.IOException {
        if (dockerClient != null) dockerClient.close();
    }

    public boolean restartContainer(String serviceName) {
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
        if (dockerClient == null) return false;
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
