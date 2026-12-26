package com.deepcommerce.apps.management.identity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SocialLoginStateRepository extends JpaRepository<SocialLoginState, Long> {
    Optional<SocialLoginState> findByState(String state);
}
