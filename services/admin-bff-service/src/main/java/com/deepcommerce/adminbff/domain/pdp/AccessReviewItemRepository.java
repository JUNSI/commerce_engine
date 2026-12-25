package com.deepcommerce.adminbff.domain.pdp;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AccessReviewItemRepository extends JpaRepository<AccessReviewItem, Long> {
    List<AccessReviewItem> findByCampaignIdOrderByIdAsc(Long campaignId);
    long countByCampaignIdAndStatus(Long campaignId, String status);
}
