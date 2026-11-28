package com.deepcommerce.fapiao.application.service;

import com.deepcommerce.fapiao.domain.entity.Fapiao;
import com.deepcommerce.fapiao.domain.repository.FapiaoRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FapiaoService {
    private final FapiaoRepository repository;

    public Fapiao findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Fapiao not found: " + id));
    }

    public Fapiao findByFapiaoNo(String fapiaoNo) {
        return repository.findByFapiaoNo(fapiaoNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Fapiao not found: " + fapiaoNo));
    }

    public List<Fapiao> findByOrderNo(String orderNo) {
        return repository.findByOrderNo(orderNo);
    }

    public Page<Fapiao> listByCustomer(String customerId, Pageable pageable) {
        return repository.findByCustomerIdAndStatus(customerId, "ACTIVE", pageable);
    }

    @Transactional
    public Fapiao create(Fapiao fapiao) {
        fapiao.setFapiaoNo("FAP" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        fapiao.setStatus("PENDING");
        return repository.save(fapiao);
    }

    @Transactional
    public Fapiao update(Long id, Fapiao update) {
        Fapiao fapiao = findById(id);
        if (update.getTitle() != null) fapiao.setTitle(update.getTitle());
        if (update.getTaxNo() != null) fapiao.setTaxNo(update.getTaxNo());
        if (update.getEmail() != null) fapiao.setEmail(update.getEmail());
        if (update.getPhone() != null) fapiao.setPhone(update.getPhone());
        if (update.getBankName() != null) fapiao.setBankName(update.getBankName());
        if (update.getBankAccount() != null) fapiao.setBankAccount(update.getBankAccount());
        if (update.getCompanyAddress() != null) fapiao.setCompanyAddress(update.getCompanyAddress());
        if (update.getCompanyPhone() != null) fapiao.setCompanyPhone(update.getCompanyPhone());
        if (update.getItemsJson() != null) fapiao.setItemsJson(update.getItemsJson());
        return repository.save(fapiao);
    }

    @Transactional
    public Fapiao issue(Long id, String externalSerialNo, String pdfUrl) {
        Fapiao fapiao = findById(id);
        fapiao.setStatus("ISSUED");
        fapiao.setIssuedAt(LocalDateTime.now());
        fapiao.setExternalSerialNo(externalSerialNo);
        fapiao.setExternalPdfUrl(pdfUrl);
        return repository.save(fapiao);
    }

    @Transactional
    public Fapiao recordFailure(Long id, String errorMessage) {
        Fapiao fapiao = findById(id);
        fapiao.setStatus("FAILED");
        fapiao.setErrorMessage(errorMessage);
        return repository.save(fapiao);
    }

    @Transactional
    public void delete(Long id) {
        Fapiao fapiao = findById(id);
        fapiao.setStatus("CANCELLED");
        repository.save(fapiao);
    }

    @Transactional
    public Fapiao redFlush(Long id, String reason) {
        Fapiao original = findById(id);
        if (!"ISSUED".equals(original.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Only ISSUED fapiao can be red-flushed");
        }
        original.setStatus("RED_FLUSHED");
        repository.save(original);

        Fapiao red = new Fapiao();
        red.setFapiaoNo("FAP" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        red.setOrderNo(original.getOrderNo());
        red.setCustomerId(original.getCustomerId());
        red.setType(original.getType());
        red.setTitle(original.getTitle());
        red.setTaxNo(original.getTaxNo());
        red.setAmount(original.getAmount().negate());
        red.setEmail(original.getEmail());
        red.setPhone(original.getPhone());
        red.setBankName(original.getBankName());
        red.setBankAccount(original.getBankAccount());
        red.setCompanyAddress(original.getCompanyAddress());
        red.setCompanyPhone(original.getCompanyPhone());
        red.setItemsJson(original.getItemsJson());
        red.setProvider(original.getProvider());
        red.setOriginalFapiaoNo(original.getFapiaoNo());
        red.setRedFlushReason(reason);
        red.setStatus("PENDING");
        return repository.save(red);
    }
}
