package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.campaign.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class CampaignAdminGrpcTest extends AdminGrpcContract<CampaignAdminClient> {
    CampaignAdminGrpcTest() {
        super(new CampaignAdminClient(), CampaignAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listCampaigns() throws IOException {
        var request = ListCampaignsRequest.newBuilder().setPage(3).setSize(17).setStatus("OPEN").build();
        var first = Campaign.newBuilder().setId(431L).build();
        var second = Campaign.newBuilder().setId(207L).build();
        var reply = ListCampaignsResponse.newBuilder()
                .addCampaigns(first).addCampaigns(second).build();
        check(CampaignAdminServiceGrpc.getListCampaignsMethod(), request, reply,
                () -> client.listCampaigns(3, 17, "OPEN"),
                List.of(first, second), List.of());
    }

    @Test
    void getCampaign() throws IOException {
        var request = GetCampaignRequest.newBuilder().setId(431L).build();
        var reply = Campaign.newBuilder().setId(431L).build();
        check(CampaignAdminServiceGrpc.getGetCampaignMethod(), request, reply,
                () -> client.getCampaign(431L),
                reply, null);
    }

    @Test
    void createCampaign() throws IOException {
        var request = CreateCampaignRequest.newBuilder().setCode("code-31").setName("name-31")
                .setType("type-31").setValue(5).build();
        var reply = Campaign.newBuilder().setId(431L).build();
        check(CampaignAdminServiceGrpc.getCreateCampaignMethod(), request, reply,
                () -> client.createCampaign(request),
                reply, null);
    }

    @Test
    void updateCampaign() throws IOException {
        var request = UpdateCampaignRequest.newBuilder().setId(431L).setCode("code-31")
                .setName("name-31").setType("type-31").build();
        var reply = Campaign.newBuilder().setId(431L).build();
        check(CampaignAdminServiceGrpc.getUpdateCampaignMethod(), request, reply,
                () -> client.updateCampaign(request),
                reply, null);
    }

    @Test
    void deleteCampaign() throws IOException {
        var request = DeleteCampaignRequest.newBuilder().setId(431L).build();
        var reply = DeleteCampaignResponse.newBuilder().setSuccess(true).build();
        check(CampaignAdminServiceGrpc.getDeleteCampaignMethod(), request, reply,
                () -> client.deleteCampaign(431L),
                true, false);
    }
}
