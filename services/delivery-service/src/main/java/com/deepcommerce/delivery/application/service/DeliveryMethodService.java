package com.deepcommerce.delivery.application.service;

import com.deepcommerce.delivery.domain.entity.DeliveryMethod;
import com.deepcommerce.delivery.domain.repository.DeliveryMethodRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DeliveryMethodService {
    private final DeliveryMethodRepository repository;

    public DeliveryMethod findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Delivery method not found: " + id));
    }

    public DeliveryMethod findByMethodCode(String methodCode) {
        return repository.findByMethodCode(methodCode)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Delivery method not found: " + methodCode));
    }

    public List<DeliveryMethod> findActiveByCountry(String countryCode) {
        return repository.findByCountryCodeAndStatusOrderBySortOrderAsc(countryCode, "ACTIVE");
    }

    public List<DeliveryMethod> findExpressMethods() {
        return repository.findByExpressTrueAndStatus("ACTIVE");
    }

    public Page<DeliveryMethod> listByType(String type, Pageable pageable) {
        return repository.findByTypeAndStatus(type, "ACTIVE", pageable);
    }

    public Page<DeliveryMethod> list(Pageable pageable) {
        return repository.findAll(pageable);
    }

    @Transactional
    public DeliveryMethod create(DeliveryMethod method) {
        if (method.getMethodCode() == null || method.getMethodCode().isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "methodCode is required");
        }
        method.setStatus("ACTIVE");
        return repository.save(method);
    }

    @Transactional
    public DeliveryMethod update(Long id, DeliveryMethod update) {
        DeliveryMethod method = findById(id);
        if (update.getName() != null) method.setName(update.getName());
        if (update.getProvider() != null) method.setProvider(update.getProvider());
        if (update.getType() != null) method.setType(update.getType());
        if (update.getDescription() != null) method.setDescription(update.getDescription());
        if (update.getBaseFee() != null) method.setBaseFee(update.getBaseFee());
        if (update.getWeightFeeRate() != null) method.setWeightFeeRate(update.getWeightFeeRate());
        if (update.getFreeThreshold() != null) method.setFreeThreshold(update.getFreeThreshold());
        if (update.getMaxWeightKg() != null) method.setMaxWeightKg(update.getMaxWeightKg());
        if (update.getEstimatedDaysMin() != null) method.setEstimatedDaysMin(update.getEstimatedDaysMin());
        if (update.getEstimatedDaysMax() != null) method.setEstimatedDaysMax(update.getEstimatedDaysMax());
        if (update.getCountryCode() != null) method.setCountryCode(update.getCountryCode());
        if (update.getRegionCodes() != null) method.setRegionCodes(update.getRegionCodes());
        if (update.getExpress() != null) method.setExpress(update.getExpress());
        if (update.getCodSupported() != null) method.setCodSupported(update.getCodSupported());
        if (update.getPickupSupported() != null) method.setPickupSupported(update.getPickupSupported());
        if (update.getSortOrder() != null) method.setSortOrder(update.getSortOrder());
        if (update.getStatus() != null) method.setStatus(update.getStatus());
        return repository.save(method);
    }

    @Transactional
    public void delete(Long id) {
        DeliveryMethod method = findById(id);
        method.setStatus("INACTIVE");
        repository.save(method);
    }

    public BigDecimal calculateShippingFee(Long methodId, BigDecimal orderAmount, BigDecimal weightKg) {
        DeliveryMethod method = findById(methodId);
        if (method.getFreeThreshold() != null && orderAmount.compareTo(method.getFreeThreshold()) >= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal fee = method.getBaseFee();
        if (weightKg != null && method.getWeightFeeRate() != null) {
            fee = fee.add(weightKg.multiply(method.getWeightFeeRate()));
        }
        return fee.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Calculate estimated delivery date range based on method and store lead time.
     */
    public java.time.LocalDate[] calculateEdd(Long methodId, Integer storeLeadTimeHours, java.time.LocalTime cutoffTime) {
        DeliveryMethod method = findById(methodId);
        java.time.LocalDate now = java.time.LocalDate.now();
        int baseMin = method.getEstimatedDaysMin() != null ? method.getEstimatedDaysMin() : 1;
        int baseMax = method.getEstimatedDaysMax() != null ? method.getEstimatedDaysMax() : 3;

        int leadTimeDays = 0;
        if (storeLeadTimeHours != null) {
            leadTimeDays = (int) Math.ceil(storeLeadTimeHours / 24.0);
        }
        if (cutoffTime != null && java.time.LocalTime.now().isAfter(cutoffTime)) {
            leadTimeDays += 1;
        }
        return new java.time.LocalDate[]{
                now.plusDays(baseMin + leadTimeDays),
                now.plusDays(baseMax + leadTimeDays)
        };
    }
}
