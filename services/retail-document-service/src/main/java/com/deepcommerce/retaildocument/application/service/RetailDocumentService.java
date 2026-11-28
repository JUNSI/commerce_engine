package com.deepcommerce.retaildocument.application.service;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.retaildocument.domain.entity.RetailDocument;
import com.deepcommerce.retaildocument.domain.repository.RetailDocumentRepository;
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
public class RetailDocumentService {
    private final RetailDocumentRepository repository;

    public RetailDocument findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Document not found: " + id));
    }

    public RetailDocument findByDocumentNo(String documentNo) {
        return repository.findByDocumentNo(documentNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Document not found: " + documentNo));
    }

    public List<RetailDocument> findByOrderNo(String orderNo) {
        return repository.findByOrderNo(orderNo);
    }

    public Page<RetailDocument> listByCustomer(String customerId, Pageable pageable) {
        return repository.findByCustomerId(customerId, pageable);
    }

    @Transactional
    public RetailDocument create(RetailDocument document) {
        document.setDocumentNo("DOC" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        document.setStatus("ACTIVE");
        document.setPrintCount(0);
        return repository.save(document);
    }

    @Transactional
    public RetailDocument update(Long id, RetailDocument update) {
        RetailDocument doc = findById(id);
        if (update.getTotalAmount() != null) doc.setTotalAmount(update.getTotalAmount());
        if (update.getItemsJson() != null) doc.setItemsJson(update.getItemsJson());
        if (update.getPaymentsJson() != null) doc.setPaymentsJson(update.getPaymentsJson());
        if (update.getPdfUrl() != null) doc.setPdfUrl(update.getPdfUrl());
        if (update.getEmailRecipient() != null) doc.setEmailRecipient(update.getEmailRecipient());
        return repository.save(doc);
    }

    @Transactional
    public RetailDocument recordPrint(Long id) {
        RetailDocument doc = findById(id);
        doc.setPrintCount(doc.getPrintCount() + 1);
        doc.setPrintedAt(LocalDateTime.now());
        return repository.save(doc);
    }

    @Transactional
    public RetailDocument recordEmail(Long id) {
        RetailDocument doc = findById(id);
        doc.setEmailedAt(LocalDateTime.now());
        return repository.save(doc);
    }

    @Transactional
    public RetailDocument voidDocument(Long id, String reason) {
        RetailDocument doc = findById(id);
        doc.setStatus("VOIDED");
        doc.setVoidedAt(LocalDateTime.now());
        doc.setVoidReason(reason);
        return repository.save(doc);
    }

    @Transactional
    public void delete(Long id) {
        repository.deleteById(id);
    }
}
