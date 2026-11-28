package com.deepcommerce.notification.application.service;

import com.deepcommerce.notification.domain.entity.NotificationTemplate;
import com.deepcommerce.notification.domain.repository.NotificationTemplateRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationTemplateService {
    private final NotificationTemplateRepository repository;
    private final TemplateEngine templateEngine;

    public NotificationTemplate findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Template not found"));
    }

    public Page<NotificationTemplate> list(Pageable pageable) {
        return repository.findAll(pageable);
    }

    public List<NotificationTemplate> findActive() {
        return repository.findByActiveTrue();
    }

    @Transactional
    public NotificationTemplate create(NotificationTemplate template) {
        return repository.save(template);
    }

    @Transactional
    public NotificationTemplate update(Long id, NotificationTemplate update) {
        NotificationTemplate t = findById(id);
        if (update.getName() != null) t.setName(update.getName());
        if (update.getSubject() != null) t.setSubject(update.getSubject());
        if (update.getContent() != null) t.setContent(update.getContent());
        if (update.getChannel() != null) t.setChannel(update.getChannel());
        t.setActive(update.isActive());
        return repository.save(t);
    }

    public String render(Long id, java.util.Map<String, Object> context) {
        NotificationTemplate t = findById(id);
        return templateEngine.render(t.getContent(), context);
    }
}
