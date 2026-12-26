package com.deepcommerce.notification;

import com.deepcommerce.notification.application.service.NotificationService;
import com.deepcommerce.notification.domain.repository.NotificationRepository;
import com.deepcommerce.notification.application.service.TemplateEngine;
import com.deepcommerce.notification.domain.repository.NotificationTemplateRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository repository;

    @Mock
    private NotificationTemplateRepository templates;

    @Test
    void shouldCreateEntity() {
        var service = new NotificationService(repository, templates, new TemplateEngine(), new ObjectMapper());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var entity = service.create("SMS", "13800138000", "WELCOME", "C001", null, Map.of());
        assertThat(entity).isNotNull();
        assertThat(entity.getTemplateCode()).isEqualTo("WELCOME");
        assertThat(entity.getVariablesJson()).isEqualTo("{}");
        assertThat(entity.getStatus()).isEqualTo("QUEUED");
    }
}
