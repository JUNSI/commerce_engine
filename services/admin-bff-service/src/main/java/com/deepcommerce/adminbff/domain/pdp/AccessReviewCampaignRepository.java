package com.deepcommerce.adminbff.domain.pdp;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AccessReviewCampaignRepository extends JpaRepository<AccessReviewCampaign, Long> {
    Optional<AccessReviewCampaign> findByCampaignNo(String campaignNo);
    List<AccessReviewCampaign> findByTenantIdOrderByCreatedAtDesc(String tenantId);
}
