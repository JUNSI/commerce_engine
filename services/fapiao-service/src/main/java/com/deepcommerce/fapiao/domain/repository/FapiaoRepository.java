package com.deepcommerce.fapiao.domain.repository;

import com.deepcommerce.fapiao.domain.entity.Fapiao;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FapiaoRepository extends JpaRepository<Fapiao, Long> {
    Optional<Fapiao> findByFapiaoNo(String fapiaoNo);

    List<Fapiao> findByOrderNo(String orderNo);

    Page<Fapiao> findByCustomerIdAndStatus(String customerId, String status, Pageable pageable);

    Optional<Fapiao> findByExternalSerialNo(String externalSerialNo);
}
