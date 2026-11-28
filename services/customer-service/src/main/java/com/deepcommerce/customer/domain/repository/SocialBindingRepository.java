package com.deepcommerce.customer.domain.repository;

import com.deepcommerce.customer.domain.entity.SocialBinding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SocialBindingRepository extends JpaRepository<SocialBinding, Long> {
    List<SocialBinding> findByCustomerId(Long customerId);
}
