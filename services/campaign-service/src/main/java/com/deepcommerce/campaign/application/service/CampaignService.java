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
}
