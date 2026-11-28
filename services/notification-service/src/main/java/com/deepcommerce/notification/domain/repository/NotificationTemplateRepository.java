package com.deepcommerce.notification.domain.repository;

import com.deepcommerce.notification.domain.entity.NotificationTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface NotificationTemplateRepository extends JpaRepository<NotificationTemplate, Long> {
    List<NotificationTemplate> findByActiveTrue();

    Optional<NotificationTemplate> findByTemplateCodeAndActiveTrue(String templateCode);
}
