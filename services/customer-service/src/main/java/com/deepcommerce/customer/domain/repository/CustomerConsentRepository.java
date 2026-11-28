package com.deepcommerce.customer.domain.repository;

import com.deepcommerce.customer.domain.entity.CustomerConsent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CustomerConsentRepository extends JpaRepository<CustomerConsent, Long> {
    List<CustomerConsent> findByCustomerId(Long customerId);
}
