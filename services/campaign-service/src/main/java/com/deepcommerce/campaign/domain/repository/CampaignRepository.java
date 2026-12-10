package com.deepcommerce.campaign.domain.repository;

import com.deepcommerce.campaign.domain.entity.Campaign;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface CampaignRepository extends JpaRepository<Campaign, Long> {
    Optional<Campaign> findByCampaignNo(String campaignNo);

    List<Campaign> findByTypeAndStatus(String type, String status);

    Page<Campaign> findByStatus(String status, Pageable pageable);

    List<Campaign> findByChannelAndStatus(String channel, String status);

    List<Campaign> findByStartAtLessThanEqualAndEndAtGreaterThanEqualAndStatus(
            LocalDateTime now1, LocalDateTime now2, String status);

    List<Campaign> findByDisplayStatusAndFeaturedTrueAndStatusOrderBySortOrderDesc(
            String displayStatus, String status);

    List<Campaign> findByDisplayStatusAndStatusAndEndAtGreaterThanEqualOrderBySortOrderDesc(
            String displayStatus, String status, LocalDateTime now);

    List<Campaign> findByDisplayStatusAndStatusAndStartAtGreaterThanOrderByStartAtAsc(
            String displayStatus, String status, LocalDateTime now);
}
