package com.deepcommerce.retaildocument.domain.repository;

import com.deepcommerce.retaildocument.domain.entity.RetailDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RetailDocumentRepository extends JpaRepository<RetailDocument, Long> {
    Optional<RetailDocument> findByDocumentNo(String documentNo);

    List<RetailDocument> findByOrderNo(String orderNo);

    Page<RetailDocument> findByCustomerId(String customerId, Pageable pageable);

    List<RetailDocument> findByDocumentTypeAndStatus(String documentType, String status);
}
