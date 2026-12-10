package com.deepcommerce.campaign.adapter.grpc;

import com.deepcommerce.campaign.domain.repository.CampaignRepository;
import com.deepcommerce.proto.campaign.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class CampaignAdminGrpcService extends CampaignAdminServiceGrpc.CampaignAdminServiceImplBase {

    private final CampaignRepository campaignRepository;
    private static final DateTimeFormatter DTF = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    @Override
    public void listCampaigns(ListCampaignsRequest request, StreamObserver<ListCampaignsResponse> responseObserver) {
        try {
            Page<com.deepcommerce.campaign.domain.entity.Campaign> page;
            PageRequest pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                page = campaignRepository.findByStatus(request.getStatus(), pr);
            } else {
                page = campaignRepository.findAll(pr);
            }
            ListCampaignsResponse.Builder builder = ListCampaignsResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(c -> builder.addCampaigns(toProto(c)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list campaigns", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getCampaign(GetCampaignRequest request, StreamObserver<com.deepcommerce.proto.campaign.Campaign> responseObserver) {
        try {
            com.deepcommerce.campaign.domain.entity.Campaign campaign = campaignRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Campaign not found: " + request.getId()));
            responseObserver.onNext(toProto(campaign));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get campaign {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createCampaign(CreateCampaignRequest request, StreamObserver<com.deepcommerce.proto.campaign.Campaign> responseObserver) {
        try {
            com.deepcommerce.campaign.domain.entity.Campaign c = new com.deepcommerce.campaign.domain.entity.Campaign();
            c.setCampaignNo(request.getCode());
            c.setName(request.getName());
            c.setType(request.getType());
            c.setDiscountValue(BigDecimal.valueOf(request.getValue()));
            c.setStatus(request.getStatus());
            if (request.getStartAt() != null && !request.getStartAt().isEmpty()) {
                c.setStartAt(LocalDateTime.parse(request.getStartAt(), DTF));
            }
            if (request.getEndAt() != null && !request.getEndAt().isEmpty()) {
                c.setEndAt(LocalDateTime.parse(request.getEndAt(), DTF));
            }
            com.deepcommerce.campaign.domain.entity.Campaign saved = campaignRepository.save(c);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create campaign", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateCampaign(UpdateCampaignRequest request, StreamObserver<com.deepcommerce.proto.campaign.Campaign> responseObserver) {
        try {
            com.deepcommerce.campaign.domain.entity.Campaign c = campaignRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Campaign not found: " + request.getId()));
            if (!request.getCode().isEmpty()) c.setCampaignNo(request.getCode());
            if (!request.getName().isEmpty()) c.setName(request.getName());
            if (!request.getType().isEmpty()) c.setType(request.getType());
            c.setDiscountValue(BigDecimal.valueOf(request.getValue()));
            if (!request.getStatus().isEmpty()) c.setStatus(request.getStatus());
            if (request.getStartAt() != null && !request.getStartAt().isEmpty()) {
                c.setStartAt(LocalDateTime.parse(request.getStartAt(), DTF));
            }
            if (request.getEndAt() != null && !request.getEndAt().isEmpty()) {
                c.setEndAt(LocalDateTime.parse(request.getEndAt(), DTF));
            }
            com.deepcommerce.campaign.domain.entity.Campaign saved = campaignRepository.save(c);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update campaign {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void deleteCampaign(DeleteCampaignRequest request, StreamObserver<DeleteCampaignResponse> responseObserver) {
        try {
            campaignRepository.deleteById(request.getId());
            responseObserver.onNext(DeleteCampaignResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to delete campaign {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.campaign.Campaign toProto(com.deepcommerce.campaign.domain.entity.Campaign c) {
        com.deepcommerce.proto.campaign.Campaign.Builder b = com.deepcommerce.proto.campaign.Campaign.newBuilder()
                .setId(c.getId())
                .setCode(c.getCampaignNo() != null ? c.getCampaignNo() : "")
                .setName(c.getName() != null ? c.getName() : "")
                .setType(c.getType() != null ? c.getType() : "")
                .setValue(c.getDiscountValue() != null ? c.getDiscountValue().intValue() : 0)
                .setStatus(c.getStatus() != null ? c.getStatus() : "");
        if (c.getStartAt() != null) b.setStartAt(c.getStartAt().toString());
        if (c.getEndAt() != null) b.setEndAt(c.getEndAt().toString());
        if (c.getCreatedAt() != null) b.setCreatedAt(c.getCreatedAt().toString());
        if (c.getUpdatedAt() != null) b.setUpdatedAt(c.getUpdatedAt().toString());
        return b.build();
    }
}
