package com.deepcommerce.customer;

import com.deepcommerce.customer.adapter.amqp.CustomerEventPublisher;
import com.deepcommerce.customer.domain.entity.Customer;
import com.deepcommerce.customer.domain.entity.CustomerPiiRecord;
import com.deepcommerce.customer.domain.repository.CustomerPiiRepository;
import com.deepcommerce.customer.infrastructure.vault.PiiVaultService;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

    @Mock
    private CustomerRepository repository;

    @Mock
    private PiiEncryptor piiEncryptor;

    @Mock
    private CustomerEventPublisher eventPublisher;

    @Mock
    private CustomerPiiRepository piiRepository;

    @Mock
    private PiiVaultService vault;

    @InjectMocks
    private CustomerService service;

    @Test
    void shouldCreateEntity() {
        String email = "test@example.com";
        String mobile = "13800138000";
        when(repository.save(any())).thenAnswer(inv -> {
            Customer saved = inv.getArgument(0);
            saved.setId(41L);
            return saved;
        });
        when(piiEncryptor.encrypt(email)).thenReturn("encrypted-email");
        when(piiEncryptor.encrypt(mobile)).thenReturn("encrypted-mobile");
        when(piiEncryptor.encrypt("Test User")).thenReturn("encrypted-name");
        when(vault.store("encrypted-email")).thenReturn("vault-ref");

        var entity = service.createCustomer(email, mobile, "password", "Test User", null, null, null);

        assertThat(entity).isNotNull();
        assertThat(entity.getCustomerNo()).isNotBlank();
        assertThat(entity.getTier()).isEqualTo("STANDARD");
        assertThat(entity.getStatus()).isEqualTo("ACTIVE");
        verify(eventPublisher).publishCustomerRegistered(entity.getCustomerNo(), email, entity.getTier());
        var captured = ArgumentCaptor.forClass(CustomerPiiRecord.class);
        verify(piiRepository).save(captured.capture());
        var pii = captured.getValue();
        assertThat(pii.getCustomerId()).isEqualTo(entity.getId());
        assertThat(pii.getCustomerNo()).isEqualTo(entity.getCustomerNo());
        assertThat(pii.getEmailEncrypted()).isEqualTo("encrypted-email");
        assertThat(pii.getMobileEncrypted()).isEqualTo("encrypted-mobile");
        assertThat(pii.getNameEncrypted()).isEqualTo("encrypted-name");
        assertThat(pii.getVaultRef()).isEqualTo("vault-ref");
    }
}
