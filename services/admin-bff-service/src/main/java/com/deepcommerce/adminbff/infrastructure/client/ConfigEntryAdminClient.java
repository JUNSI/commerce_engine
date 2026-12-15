package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.configuration.*;
import io.grpc.StatusRuntimeException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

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
        } catch (StatusRuntimeException failure) {
            throw translate(failure);
        }
    }

    public ConfigEntry getConfigEntry(Long id) {
        try {
            GetConfigEntryRequest req = GetConfigEntryRequest.newBuilder().setId(id).build();
            return configEntryStub.getConfigEntry(req);
        } catch (StatusRuntimeException failure) {
            throw translate(failure);
        }
    }

    public ConfigEntry createConfigEntry(CreateConfigEntryRequest req) {
        try {
            return configEntryStub.createConfigEntry(req);
        } catch (StatusRuntimeException failure) {
            throw translate(failure);
        }
    }

    public ConfigEntry updateConfigEntry(UpdateConfigEntryRequest req) {
        try {
            return configEntryStub.updateConfigEntry(req);
        } catch (StatusRuntimeException failure) {
            throw translate(failure);
        }
    }

    public boolean deleteConfigEntry(Long id) {
        try {
            DeleteConfigEntryRequest req = DeleteConfigEntryRequest.newBuilder().setId(id).build();
            return configEntryStub.deleteConfigEntry(req).getSuccess();
        } catch (StatusRuntimeException failure) {
            throw translate(failure);
        }
    }

    private static ResponseStatusException translate(StatusRuntimeException failure) {
        HttpStatus status = switch (failure.getStatus().getCode()) {
            case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID_ARGUMENT -> HttpStatus.BAD_REQUEST;
            case ABORTED, ALREADY_EXISTS -> HttpStatus.CONFLICT;
            default -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return new ResponseStatusException(status, "Configuration request failed");
    }
}
