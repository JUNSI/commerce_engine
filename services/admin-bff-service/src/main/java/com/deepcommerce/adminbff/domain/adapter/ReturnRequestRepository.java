package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReturnRequestRepository extends JpaRepository<ReturnRequest, Long>, JpaSpecificationExecutor<ReturnRequest> {
    Optional<ReturnRequest> findByReturnNo(String returnNo);
    List<ReturnRequest> findByOrderNo(String orderNo);
    List<ReturnRequest> findByStatus(String status);
    long countByStatus(String status);
}