package com.deepcommerce.notification.domain.repository;

import com.deepcommerce.notification.domain.entity.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {
    Optional<Notification> findByNotificationNo(String notificationNo);

    Page<Notification> findByCustomerId(String customerId, Pageable pageable);

    List<Notification> findByOrderNo(String orderNo);

    Page<Notification> findByChannelAndStatus(String channel, String status, Pageable pageable);

    List<Notification> findByStatusAndRetryCountLessThan(String status, Integer maxRetries);

    long countByRecipientAndChannelAndCreatedAtAfter(String recipient, String channel, java.time.LocalDateTime after);
}
