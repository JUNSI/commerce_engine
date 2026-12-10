package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.campaign.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class CampaignAdminClient {

    @GrpcClient("campaign-service")
    private CampaignAdminServiceGrpc.CampaignAdminServiceBlockingStub campaignStub;

    public List<Campaign> listCampaigns(int page, int size, String status) {
        try {
            ListCampaignsRequest req = ListCampaignsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size)
                    .setStatus(status != null ? status : "")
                    .build();
            return campaignStub.listCampaigns(req).getCampaignsList();
        } catch (Exception e) {
            log.warn("Failed to list campaigns: {}", e.getMessage());
            return List.of();
        }
    }

    public Campaign getCampaign(Long id) {
        try {
            GetCampaignRequest req = GetCampaignRequest.newBuilder().setId(id).build();
            return campaignStub.getCampaign(req);
        } catch (Exception e) {
            log.warn("Failed to get campaign: {}", e.getMessage());
            return null;
        }
    }

    public Campaign createCampaign(CreateCampaignRequest req) {
        try {
            return campaignStub.createCampaign(req);
        } catch (Exception e) {
            log.warn("Failed to create campaign: {}", e.getMessage());
            return null;
        }
    }

    public Campaign updateCampaign(UpdateCampaignRequest req) {
        try {
            return campaignStub.updateCampaign(req);
        } catch (Exception e) {
            log.warn("Failed to update campaign: {}", e.getMessage());
            return null;
        }
    }

    public boolean deleteCampaign(Long id) {
        try {
            DeleteCampaignRequest req = DeleteCampaignRequest.newBuilder().setId(id).build();
            return campaignStub.deleteCampaign(req).getSuccess();
        } catch (Exception e) {
            log.warn("Failed to delete campaign: {}", e.getMessage());
            return false;
        }
    }
}
