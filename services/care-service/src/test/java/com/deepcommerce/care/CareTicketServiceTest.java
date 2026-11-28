package com.deepcommerce.care;

import com.deepcommerce.care.domain.entity.CareTicket;
import com.deepcommerce.care.application.service.CareTicketService;
import com.deepcommerce.care.domain.repository.CareTicketRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CareTicketServiceTest {

    @Mock
    private CareTicketRepository repository;

    @InjectMocks
    private CareTicketService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var entity = service.create(new com.deepcommerce.care.domain.entity.CareTicket());
        assertThat(entity).isNotNull();
    }
}
