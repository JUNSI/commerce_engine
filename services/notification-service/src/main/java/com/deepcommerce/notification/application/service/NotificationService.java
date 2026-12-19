package com.deepcommerce.notification.application.service;

import com.deepcommerce.notification.domain.entity.Notification;
import com.deepcommerce.notification.domain.entity.NotificationTemplate;
import com.deepcommerce.notification.domain.repository.NotificationRepository;
import com.deepcommerce.notification.domain.repository.NotificationTemplateRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationService {
    private final NotificationRepository notificationRepository;
    private final NotificationTemplateRepository templateRepository;
    private final TemplateEngine templateEngine;
    private final ObjectMapper objectMapper;

    public Notification findById(Long id) {
        return notificationRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Notification not found: " + id));
    }

    public Notification findByNotificationNo(String notificationNo) {
        return notificationRepository.findByNotificationNo(notificationNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Notification not found: " + notificationNo));
    }

    public Page<Notification> listByCustomer(String customerId, Pageable pageable) {
        return notificationRepository.findByCustomerId(customerId, pageable);
    }

    public List<Notification> findByOrderNo(String orderNo) {
        return notificationRepository.findByOrderNo(orderNo);
    }

    public List<Notification> findPendingRetries() {
        return notificationRepository.findByStatusAndRetryCountLessThan("PENDING", 3);
    }

    @Transactional
    public Notification create(String channel, String recipient, String templateCode,
                                String customerId, String orderNo, Map<String, Object> variables) {
        // Rate limit: 3 per minute per recipient+channel
        Instant oneMinuteAgo = Instant.now().minusSeconds(60);
        long recentCount = notificationRepository.countByRecipientAndChannelAndCreatedAtAfter(recipient, channel, oneMinuteAgo);
        if (recentCount >= 3) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Rate limit exceeded for recipient " + recipient);
        }

        NotificationTemplate template = null;
        String content = null;
        String subject = null;
        if (templateCode != null) {
            Optional<NotificationTemplate> opt = templateRepository.findByTemplateCodeAndActiveTrue(templateCode);
            if (opt.isPresent()) {
                template = opt.get();
                content = templateEngine.render(template.getContent(), variables);
                subject = template.getSubject();
            }
        }

        Notification notification = new Notification();
        notification.setNotificationNo("NTF" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        notification.setChannel(channel);
        notification.setRecipient(recipient);
        notification.setTemplateCode(templateCode);
        notification.setCustomerId(customerId);
        notification.setOrderNo(orderNo);
        notification.setSubject(subject);
        notification.setContent(content);
        notification.setStatus("QUEUED");
        notification.setRetryCount(0);
        notification.setMaxRetries(3);
        try {
            notification.setVariablesJson(objectMapper.writeValueAsString(variables));
        } catch (JsonProcessingException e) {
            notification.setVariablesJson("{}");
        }
        return notificationRepository.save(notification);
    }

    /** R3-1105: Resend a previously sent/failed notification. */
    @Transactional
    public Notification resend(Long id) {
        Notification original = findById(id);
        if (!"FAILED".equals(original.getStatus()) && !"SENT".equals(original.getStatus()) && !"DEAD".equals(original.getStatus())) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Only FAILED/SENT/DEAD notifications can be resent");
        }
        Notification resent = new Notification();
        resent.setNotificationNo("NTF" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        resent.setChannel(original.getChannel());
        resent.setRecipient(original.getRecipient());
        resent.setTemplateCode(original.getTemplateCode());
        resent.setCustomerId(original.getCustomerId());
        resent.setOrderNo(original.getOrderNo());
        resent.setSubject(original.getSubject());
        resent.setContent(original.getContent());
        resent.setStatus("QUEUED");
        resent.setRetryCount(0);
        resent.setMaxRetries(3);
        resent.setVariablesJson(original.getVariablesJson());
        return notificationRepository.save(resent);
    }

    @Transactional
    public Notification markSent(Long id, String externalMessageId) {
        Notification n = findById(id);
        n.setStatus("SENT");
        n.setSentAt(LocalDateTime.now());
        n.setExternalMessageId(externalMessageId);
        return notificationRepository.save(n);
    }

    @Transactional
    public Notification markDelivered(Long id) {
        Notification n = findById(id);
        n.setStatus("DELIVERED");
        n.setDeliveredAt(LocalDateTime.now());
        return notificationRepository.save(n);
    }

    @Transactional
    public Notification markRead(Long id) {
        Notification n = findById(id);
        n.setReadAt(LocalDateTime.now());
        return notificationRepository.save(n);
    }

    @Transactional
    public Notification recordFailure(Long id, String errorMessage) {
        Notification n = findById(id);
        n.setRetryCount(n.getRetryCount() + 1);
        n.setErrorMessage(errorMessage);
        if (n.getRetryCount() >= n.getMaxRetries()) {
            n.setStatus("DEAD");
            log.warn("Notification {} reached max retries, marked DEAD", n.getNotificationNo());
        } else {
            n.setStatus("FAILED");
        }
        return notificationRepository.save(n);
    }

    @Transactional
    public void delete(Long id) {
        notificationRepository.deleteById(id);
    }
}
