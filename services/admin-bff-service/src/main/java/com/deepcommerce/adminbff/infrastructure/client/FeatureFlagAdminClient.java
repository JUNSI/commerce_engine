package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.configuration.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class FeatureFlagAdminClient {

    @GrpcClient("configuration-service")
    private FeatureFlagAdminServiceGrpc.FeatureFlagAdminServiceBlockingStub featureFlagStub;

    public List<FeatureFlag> listFeatureFlags(int page, int size, boolean enabled) {
        try {
            ListFeatureFlagsRequest req = ListFeatureFlagsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size)
                    .setEnabled(enabled)
                    .build();
            return featureFlagStub.listFeatureFlags(req).getFlagsList();
        } catch (Exception e) {
            log.warn("Failed to list feature flags: {}", e.getMessage());
            throw new IllegalStateException("Legacy feature flag read service is unavailable");
        }
    }

    public FeatureFlag getFeatureFlag(Long id) {
        try {
            GetFeatureFlagRequest req = GetFeatureFlagRequest.newBuilder().setId(id).build();
            return featureFlagStub.getFeatureFlag(req);
        } catch (Exception e) {
            log.warn("Failed to get feature flag: {}", e.getMessage());
            return null;
        }
    }

    public FeatureFlag createFeatureFlag(CreateFeatureFlagRequest req) {
        try {
            return featureFlagStub.createFeatureFlag(req);
        } catch (Exception e) {
            log.warn("Failed to create feature flag: {}", e.getMessage());
            return null;
        }
    }

    public FeatureFlag updateFeatureFlag(UpdateFeatureFlagRequest req) {
        try {
            return featureFlagStub.updateFeatureFlag(req);
        } catch (Exception e) {
            log.warn("Failed to update feature flag: {}", e.getMessage());
            return null;
        }
    }

    public boolean deleteFeatureFlag(Long id) {
        try {
            DeleteFeatureFlagRequest req = DeleteFeatureFlagRequest.newBuilder().setId(id).build();
            return featureFlagStub.deleteFeatureFlag(req).getSuccess();
        } catch (Exception e) {
            log.warn("Failed to delete feature flag: {}", e.getMessage());
            return false;
        }
    }
}
