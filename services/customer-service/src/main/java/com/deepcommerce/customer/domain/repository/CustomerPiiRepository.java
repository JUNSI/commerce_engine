package com.deepcommerce.customer.domain.repository;

import com.deepcommerce.customer.domain.entity.CustomerPiiRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CustomerPiiRepository extends JpaRepository<CustomerPiiRecord, Long> {
    Optional<CustomerPiiRecord> findByCustomerId(Long customerId);
    Optional<CustomerPiiRecord> findByEmailHash(String emailHash);
    Optional<CustomerPiiRecord> findByMobileHash(String mobileHash);
    void deleteByCustomerId(Long customerId);
}
