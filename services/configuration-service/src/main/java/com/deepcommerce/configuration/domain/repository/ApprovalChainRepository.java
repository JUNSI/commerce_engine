package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.ApprovalChain;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ApprovalChainRepository extends JpaRepository<ApprovalChain, Long> {
    Optional<ApprovalChain> findByChainCode(String chainCode);
}
