package com.deepcommerce.address;

import com.deepcommerce.address.domain.entity.Address;
import com.deepcommerce.address.application.service.AddressService;
import com.deepcommerce.address.domain.repository.AddressRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AddressServiceTest {

    @Mock
    private AddressRepository repository;

    @InjectMocks
    private AddressService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        Address e = new Address();
        e.setStreet("Test");
        var entity = service.create(e);
        assertThat(entity).isNotNull();
    }
}
