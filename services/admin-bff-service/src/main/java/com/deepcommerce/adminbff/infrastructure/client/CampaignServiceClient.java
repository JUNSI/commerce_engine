package com.deepcommerce.adminbff.infrastructure.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class CampaignServiceClient {
    private final WebClient.Builder webClientBuilder;

    @Value("${service.campaign.url:http://campaign-service:8087}")
    private String campaignServiceUrl;

    private WebClient getClient() {
        return webClientBuilder.baseUrl(campaignServiceUrl).build();
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> listCampaigns(int page, int size) {
        try {
            return getClient().get()
                    .uri(uriBuilder -> uriBuilder.path("/api/v1/campaigns")
                            .queryParam("page", page).queryParam("size", size).build())
                    .retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call campaign-service listCampaigns: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getCampaign(Long id) {
        try {
            return getClient().get().uri("/api/v1/campaigns/{id}", id).retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call campaign-service getCampaign: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createCampaign(Map<String, Object> request) {
        try {
            return getClient().post().uri("/api/v1/campaigns").bodyValue(request).retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call campaign-service createCampaign: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> updateCampaign(Long id, Map<String, Object> request) {
        try {
            return getClient().put().uri("/api/v1/campaigns/{id}", id).bodyValue(request).retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call campaign-service updateCampaign: {}", e.getMessage());
            return null;
        }
    }

    public void deleteCampaign(Long id) {
        try {
            getClient().delete().uri("/api/v1/campaigns/{id}", id).retrieve().toBodilessEntity().block();
        } catch (Exception e) {
            log.warn("Failed to call campaign-service deleteCampaign: {}", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> publishCampaign(Long id) {
        try {
            return getClient().post().uri("/api/v1/campaigns/{id}/publish", id).retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call campaign-service publishCampaign: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> findApplicableCampaigns(String channel, String boutiqueCode, String customerSegment, java.util.List<String> skus) {
        try {
            return getClient().get()
                    .uri(uriBuilder -> uriBuilder.path("/api/v1/campaigns/applicable")
                            .queryParamIfPresent("channel", java.util.Optional.ofNullable(channel))
                            .queryParamIfPresent("boutiqueCode", java.util.Optional.ofNullable(boutiqueCode))
                            .queryParamIfPresent("customerSegment", java.util.Optional.ofNullable(customerSegment))
                            .queryParamIfPresent("skus", skus != null ? java.util.Optional.of(skus) : java.util.Optional.empty())
                            .build())
                    .retrieve().bodyToMono(Map.class).block();
        } catch (Exception e) {
            log.warn("Failed to call campaign-service findApplicableCampaigns: {}", e.getMessage());
            return null;
        }
    }
}
