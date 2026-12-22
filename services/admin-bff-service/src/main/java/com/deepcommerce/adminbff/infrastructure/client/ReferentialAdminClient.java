package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.referential.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class ReferentialAdminClient {

    @GrpcClient("referential-service")
    private ReferentialAdminServiceGrpc.ReferentialAdminServiceBlockingStub referentialStub;

    public List<Referential> listReferentials(int page, int size, String category, boolean active) {
        try {
            ListReferentialsRequest.Builder builder = ListReferentialsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size)
                    .setActive(active);
            if (category != null) builder.setCategory(category);
            return referentialStub.listReferentials(builder.build()).getReferentialsList();
        } catch (Exception e) {
            log.warn("Failed to list referentials: {}", e.getMessage());
            throw new ExternalDependencyUnavailableException("Referential service",
                    "referential read service is unavailable", e);
        }
    }

    /**
     * Fetches a bounded full snapshot for server-side filtering/search. The proto list
     * endpoint ignores its active flag, so callers filter active state explicitly.
     */
    public List<Referential> listAllReferentials(String category) {
        return listReferentials(0, 1000, category, false);
    }

    public Referential getReferential(Long id) {
        try {
            GetReferentialRequest req = GetReferentialRequest.newBuilder().setId(id).build();
            return referentialStub.getReferential(req);
        } catch (Exception e) {
            log.warn("Failed to get referential: {}", e.getMessage());
            return null;
        }
    }

    public Referential createReferential(CreateReferentialRequest req) {
        try {
            return referentialStub.createReferential(req);
        } catch (Exception e) {
            log.warn("Failed to create referential: {}", e.getMessage());
            return null;
        }
    }

    public Referential updateReferential(UpdateReferentialRequest req) {
        try {
            return referentialStub.updateReferential(req);
        } catch (Exception e) {
            log.warn("Failed to update referential: {}", e.getMessage());
            return null;
        }
    }

    public boolean deleteReferential(Long id) {
        try {
            DeleteReferentialRequest req = DeleteReferentialRequest.newBuilder().setId(id).build();
            return referentialStub.deleteReferential(req).getSuccess();
        } catch (Exception e) {
            log.warn("Failed to delete referential: {}", e.getMessage());
            return false;
        }
    }
}
