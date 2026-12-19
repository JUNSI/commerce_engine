package com.deepcommerce.customer;

import com.deepcommerce.customer.adapter.amqp.CustomerEventPublisher;
import com.deepcommerce.customer.domain.entity.Customer;
import com.deepcommerce.customer.application.service.CustomerService;
import com.deepcommerce.customer.domain.repository.CustomerRepository;
import com.deepcommerce.customer.domain.repository.CustomerPiiRepository;
import com.deepcommerce.customer.infrastructure.encrypt.PiiEncryptor;
import com.deepcommerce.customer.infrastructure.vault.PiiVaultService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

    @Mock
    private CustomerRepository repository;

    @Mock
    private PiiEncryptor piiEncryptor;

    @Mock
    private CustomerPiiRepository piiRepository;

    @Mock
    private PiiVaultService vaultService;

    @Mock
    private CustomerEventPublisher eventPublisher;

    @InjectMocks
    private CustomerService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> {
            Customer customer = inv.getArgument(0);
            customer.setId(42L);
            return customer;
        });
        when(piiEncryptor.encrypt("test@example.com")).thenReturn("encrypted-email");
        when(vaultService.store("encrypted-email")).thenReturn("vault-ref");
        var entity = service.createCustomer("test@example.com", "13800138000", "password", "Test User",
                null, null, null);
        assertThat(entity).isNotNull();
        assertThat(entity.getTier()).isEqualTo("STANDARD");
        assertThat(entity.getCustomerNo()).isNotBlank();
        verify(eventPublisher).publishCustomerRegistered(entity.getCustomerNo(), "test@example.com", "STANDARD");
        verify(piiRepository).save(argThat(record -> entity.getId().equals(record.getCustomerId())
                && "vault-ref".equals(record.getVaultRef())));
    }
}
