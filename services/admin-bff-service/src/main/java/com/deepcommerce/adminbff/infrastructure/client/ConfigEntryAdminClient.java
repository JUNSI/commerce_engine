package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.configuration.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class ConfigEntryAdminClient {

    @GrpcClient("configuration-service")
    private ConfigEntryAdminServiceGrpc.ConfigEntryAdminServiceBlockingStub configEntryStub;

    public List<ConfigEntry> listConfigEntries(int page, int size, String scope) {
        try {
            ListConfigEntriesRequest.Builder builder = ListConfigEntriesRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (scope != null) builder.setScope(scope);
            return configEntryStub.listConfigEntries(builder.build()).getEntriesList();
        } catch (Exception e) {
            log.warn("Failed to list config entries: {}", e.getMessage());
            throw new IllegalStateException("Legacy config entry read service is unavailable");
        }
    }

    public ConfigEntry getConfigEntry(Long id) {
        try {
            GetConfigEntryRequest req = GetConfigEntryRequest.newBuilder().setId(id).build();
            return configEntryStub.getConfigEntry(req);
        } catch (Exception e) {
            log.warn("Failed to get config entry: {}", e.getMessage());
            return null;
        }
    }

    public ConfigEntry createConfigEntry(CreateConfigEntryRequest req) {
        try {
            return configEntryStub.createConfigEntry(req);
        } catch (Exception e) {
            log.warn("Failed to create config entry: {}", e.getMessage());
            return null;
        }
    }

    public ConfigEntry updateConfigEntry(UpdateConfigEntryRequest req) {
        try {
            return configEntryStub.updateConfigEntry(req);
        } catch (Exception e) {
            log.warn("Failed to update config entry: {}", e.getMessage());
            return null;
        }
    }

    public boolean deleteConfigEntry(Long id) {
        try {
            DeleteConfigEntryRequest req = DeleteConfigEntryRequest.newBuilder().setId(id).build();
            return configEntryStub.deleteConfigEntry(req).getSuccess();
        } catch (Exception e) {
            log.warn("Failed to delete config entry: {}", e.getMessage());
            return false;
        }
    }
}
