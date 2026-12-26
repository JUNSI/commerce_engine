package com.deepcommerce.customer;

import com.deepcommerce.customer.adapter.amqp.CustomerEventPublisher;
import com.deepcommerce.customer.domain.entity.Customer;
import com.deepcommerce.customer.application.service.CustomerService;
import com.deepcommerce.customer.domain.repository.CustomerRepository;
import com.deepcommerce.customer.infrastructure.encrypt.PiiEncryptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

    @Mock
    private CustomerRepository repository;

    @Mock
    private PiiEncryptor piiEncryptor;

    @Mock
    private CustomerEventPublisher eventPublisher;

    @InjectMocks
    private CustomerService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var entity = service.createCustomer("test@example.com", "13800138000", "password", "Test User", null, null, null);
        assertThat(entity).isNotNull();
    }
}
