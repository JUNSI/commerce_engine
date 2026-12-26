package com.deepcommerce.cart.domain.ownership;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CartOwnershipRepository extends JpaRepository<CartOwnership, Long> {
    Optional<CartOwnership> findByCartId(Long cartId);
    List<CartOwnership> findByTenantIdAndMaisonId(String tenantId, String maisonId);
    Page<CartOwnership> findByTenantIdAndMaisonId(String tenantId, String maisonId, Pageable pageable);
}
