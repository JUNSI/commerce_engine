package com.deepcommerce.delivery.domain.repository;

import com.deepcommerce.delivery.domain.entity.DeliveryMethod;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DeliveryMethodRepository extends JpaRepository<DeliveryMethod, Long> {
    Optional<DeliveryMethod> findByMethodCode(String methodCode);

    List<DeliveryMethod> findByCountryCodeAndStatusOrderBySortOrderAsc(String countryCode, String status);

    List<DeliveryMethod> findByProviderAndStatus(String provider, String status);

    Page<DeliveryMethod> findByTypeAndStatus(String type, String status, Pageable pageable);

    List<DeliveryMethod> findByExpressTrueAndStatus(String status);
}
