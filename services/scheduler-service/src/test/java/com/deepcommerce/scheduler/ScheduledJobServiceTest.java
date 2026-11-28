package com.deepcommerce.scheduler;

import com.deepcommerce.scheduler.application.service.ScheduledJobService;
import com.deepcommerce.scheduler.domain.repository.ScheduledJobRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduledJobServiceTest {

    @Mock
    private ScheduledJobRepository repository;

    @InjectMocks
    private ScheduledJobService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var entity = service.create("TestJob", "TEST", "0 0 * * *", LocalDateTime.now(), "{}", 3);
        assertThat(entity).isNotNull();
        assertThat(entity.getJobName()).isEqualTo("TestJob");
    }
}
