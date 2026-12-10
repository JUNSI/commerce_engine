package com.deepcommerce.cart.domain.ownership;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CartOwnershipRepository extends JpaRepository<CartOwnership, Long> {
    Optional<CartOwnership> findByCartId(Long cartId);
}
