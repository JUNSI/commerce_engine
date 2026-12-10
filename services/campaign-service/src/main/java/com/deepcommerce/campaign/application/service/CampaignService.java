package com.deepcommerce.campaign.application.service;

import com.deepcommerce.campaign.domain.entity.Campaign;
import com.deepcommerce.campaign.domain.repository.CampaignRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CampaignService {
    private final CampaignRepository repository;

    public Campaign findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Campaign not found: " + id));
    }

    public Campaign findByCampaignNo(String campaignNo) {
        return repository.findByCampaignNo(campaignNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Campaign not found: " + campaignNo));
    }

    public Page<Campaign> list(Pageable pageable) {
        return repository.findAll(pageable);
    }

    public List<Campaign> findActiveCampaigns() {
        return repository.findByStartAtLessThanEqualAndEndAtGreaterThanEqualAndStatus(
                LocalDateTime.now(), LocalDateTime.now(), "ACTIVE");
    }

    public List<Campaign> findByType(String type) {
        return repository.findByTypeAndStatus(type, "ACTIVE");
    }

    @Transactional
    public Campaign create(Campaign campaign) {
        campaign.setCampaignNo("CMP" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        campaign.setStatus("ACTIVE");
        campaign.setUsageCount(0);
        return repository.save(campaign);
    }

    @Transactional
    public Campaign update(Long id, Campaign update) {
        Campaign campaign = findById(id);
        if (update.getName() != null) campaign.setName(update.getName());
        if (update.getType() != null) campaign.setType(update.getType());
        if (update.getDescription() != null) campaign.setDescription(update.getDescription());
        if (update.getStartAt() != null) campaign.setStartAt(update.getStartAt());
        if (update.getEndAt() != null) campaign.setEndAt(update.getEndAt());
        if (update.getDiscountType() != null) campaign.setDiscountType(update.getDiscountType());
        if (update.getDiscountValue() != null) campaign.setDiscountValue(update.getDiscountValue());
        if (update.getMinOrderAmount() != null) campaign.setMinOrderAmount(update.getMinOrderAmount());
        if (update.getMaxDiscountAmount() != null) campaign.setMaxDiscountAmount(update.getMaxDiscountAmount());
        if (update.getApplicableSkus() != null) campaign.setApplicableSkus(update.getApplicableSkus());
        if (update.getApplicableCategories() != null) campaign.setApplicableCategories(update.getApplicableCategories());
        if (update.getCustomerSegments() != null) campaign.setCustomerSegments(update.getCustomerSegments());
        if (update.getUsageLimit() != null) campaign.setUsageLimit(update.getUsageLimit());
        if (update.getPerCustomerLimit() != null) campaign.setPerCustomerLimit(update.getPerCustomerLimit());
        if (update.getChannel() != null) campaign.setChannel(update.getChannel());
        if (update.getPriority() != null) campaign.setPriority(update.getPriority());
        if (update.getStatus() != null) campaign.setStatus(update.getStatus());
        if (update.getPreSale() != null) campaign.setPreSale(update.getPreSale());
        if (update.getDepositType() != null) campaign.setDepositType(update.getDepositType());
        if (update.getDepositValue() != null) campaign.setDepositValue(update.getDepositValue());
        if (update.getDepositDueDays() != null) campaign.setDepositDueDays(update.getDepositDueDays());
        if (update.getFinalPaymentDueDays() != null) campaign.setFinalPaymentDueDays(update.getFinalPaymentDueDays());
        if (update.getEligibilityRules() != null) campaign.setEligibilityRules(update.getEligibilityRules());
        if (update.getApplicableBoutiques() != null) campaign.setApplicableBoutiques(update.getApplicableBoutiques());
        if (update.getReviewStatus() != null) campaign.setReviewStatus(update.getReviewStatus());
        // CMS fields
        if (update.getCoverImage() != null) campaign.setCoverImage(update.getCoverImage());
        if (update.getShareTitle() != null) campaign.setShareTitle(update.getShareTitle());
        if (update.getShareImage() != null) campaign.setShareImage(update.getShareImage());
        if (update.getShareDesc() != null) campaign.setShareDesc(update.getShareDesc());
        if (update.getTags() != null) campaign.setTags(update.getTags());
        if (update.getSortOrder() != null) campaign.setSortOrder(update.getSortOrder());
        if (update.getFeatured() != null) campaign.setFeatured(update.getFeatured());
        if (update.getDisplayStatus() != null) campaign.setDisplayStatus(update.getDisplayStatus());
        if (update.getViewCount() != null) campaign.setViewCount(update.getViewCount());
        if (update.getEnrollCount() != null) campaign.setEnrollCount(update.getEnrollCount());
        if (update.getEnrollmentType() != null) campaign.setEnrollmentType(update.getEnrollmentType());
        if (update.getEnrollmentStartAt() != null) campaign.setEnrollmentStartAt(update.getEnrollmentStartAt());
        if (update.getEnrollmentEndAt() != null) campaign.setEnrollmentEndAt(update.getEnrollmentEndAt());
        if (update.getCmsPageUrl() != null) campaign.setCmsPageUrl(update.getCmsPageUrl());
        return repository.save(campaign);
    }

    @Transactional
    public void delete(Long id) {
        Campaign campaign = findById(id);
        campaign.setStatus("INACTIVE");
        repository.save(campaign);
    }

    @Transactional
    public Campaign incrementUsage(Long id) {
        Campaign campaign = findById(id);
        campaign.setUsageCount(campaign.getUsageCount() + 1);
        return repository.save(campaign);
    }

    @Transactional
    public Campaign publish(Long id) {
        Campaign campaign = findById(id);
        if (!"DRAFT".equals(campaign.getReviewStatus())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Only DRAFT campaigns can be published");
        }
        campaign.setReviewStatus("PUBLISHED");
        return repository.save(campaign);
    }

    public List<Campaign> findApplicableCampaigns(String channel, String boutiqueCode,
                                                   String customerSegment, List<String> skus) {
        return findActiveCampaigns().stream()
                .filter(c -> "PUBLISHED".equals(c.getReviewStatus()))
                .filter(c -> c.getChannel() == null || "ALL".equals(c.getChannel()) || c.getChannel().equals(channel))
                .filter(c -> {
                    if (c.getApplicableBoutiques() == null || c.getApplicableBoutiques().isBlank()) return true;
                    List<String> boutiques = List.of(c.getApplicableBoutiques().split(","));
                    return boutiqueCode == null || boutiques.contains(boutiqueCode);
                })
                .filter(c -> c.getCustomerSegments() == null || c.getCustomerSegments().contains(customerSegment))
                .filter(c -> {
                    if (c.getApplicableSkus() == null || c.getApplicableSkus().isBlank()) return true;
                    List<String> applicable = List.of(c.getApplicableSkus().split(","));
                    return skus == null || skus.stream().anyMatch(applicable::contains);
                })
                .toList();
    }

    public List<Campaign> findPreSaleCampaigns() {
        return findActiveCampaigns().stream()
                .filter(c -> Boolean.TRUE.equals(c.getPreSale()))
                .filter(c -> "PUBLISHED".equals(c.getReviewStatus()))
                .toList();
    }

    public BigDecimal calculateDiscount(Long campaignId, BigDecimal orderAmount) {
        Campaign campaign = findById(campaignId);
        if (!"ACTIVE".equals(campaign.getStatus())) return BigDecimal.ZERO;
        if (campaign.getMinOrderAmount() != null && orderAmount.compareTo(campaign.getMinOrderAmount()) < 0) {
            return BigDecimal.ZERO;
        }
        if (campaign.getUsageLimit() != null && campaign.getUsageCount() >= campaign.getUsageLimit()) {
            return BigDecimal.ZERO;
        }
        BigDecimal discount = BigDecimal.ZERO;
        if ("percentage".equals(campaign.getDiscountType()) && campaign.getDiscountValue() != null) {
            discount = orderAmount.multiply(campaign.getDiscountValue().divide(BigDecimal.valueOf(100)));
        } else if ("fixed_amount".equals(campaign.getDiscountType()) && campaign.getDiscountValue() != null) {
            discount = campaign.getDiscountValue();
        }
        if (campaign.getMaxDiscountAmount() != null && discount.compareTo(campaign.getMaxDiscountAmount()) > 0) {
            discount = campaign.getMaxDiscountAmount();
        }
        return discount.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /**
     * Match the best applicable campaign from active list for given context.
     */
    public Campaign matchBestCampaign(BigDecimal orderAmount, String channel, String customerSegment, List<String> skus) {
        List<Campaign> active = findActiveCampaigns();
        return active.stream()
                .filter(c -> c.getChannel() == null || c.getChannel().equals(channel))
                .filter(c -> c.getCustomerSegments() == null || c.getCustomerSegments().contains(customerSegment))
                .filter(c -> c.getMinOrderAmount() == null || orderAmount.compareTo(c.getMinOrderAmount()) >= 0)
                .filter(c -> c.getUsageLimit() == null || c.getUsageCount() < c.getUsageLimit())
                .filter(c -> {
                    if (c.getApplicableSkus() == null || c.getApplicableSkus().isBlank()) return true;
                    List<String> applicable = List.of(c.getApplicableSkus().split(","));
                    return skus.stream().anyMatch(applicable::contains);
                })
                .max((a, b) -> {
                    int prioCompare = Integer.compare(a.getPriority() != null ? a.getPriority() : 0,
                            b.getPriority() != null ? b.getPriority() : 0);
                    if (prioCompare != 0) return prioCompare;
                    return calculateDiscount(a.getId(), orderAmount)
                            .compareTo(calculateDiscount(b.getId(), orderAmount));
                })
                .orElse(null);
    }

    // ===== Public-facing CMS methods =====

    public List<Campaign> findFeaturedCampaigns() {
        return repository.findByDisplayStatusAndFeaturedTrueAndStatusOrderBySortOrderDesc("VISIBLE", "ACTIVE");
    }

    public List<Campaign> findPublicCampaigns(String status) {
        LocalDateTime now = LocalDateTime.now();
        if ("UPCOMING".equals(status)) {
            return repository.findByDisplayStatusAndStatusAndStartAtGreaterThanOrderByStartAtAsc("VISIBLE", "ACTIVE", now);
        } else if ("EXPIRED".equals(status)) {
            return repository.findByDisplayStatusAndStatusAndEndAtGreaterThanEqualOrderBySortOrderDesc("VISIBLE", "ACTIVE", now);
        }
        // ACTIVE: currently running and visible
        return repository.findByDisplayStatusAndStatusAndEndAtGreaterThanEqualOrderBySortOrderDesc("VISIBLE", "ACTIVE", now).stream()
                .filter(c -> !c.getStartAt().isAfter(now))
                .toList();
    }

    @Transactional
    public Campaign incrementViewCount(Long id) {
        Campaign campaign = findById(id);
        campaign.setViewCount(campaign.getViewCount() + 1);
        return repository.save(campaign);
    }

    @Transactional
    public Campaign incrementEnrollCount(Long id) {
        Campaign campaign = findById(id);
        campaign.setEnrollCount(campaign.getEnrollCount() + 1);
        return repository.save(campaign);
    }
}
