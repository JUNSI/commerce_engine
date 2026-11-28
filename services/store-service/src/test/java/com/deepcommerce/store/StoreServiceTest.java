package com.deepcommerce.store;

import com.deepcommerce.store.domain.entity.Store;
import com.deepcommerce.store.application.service.StoreService;
import com.deepcommerce.store.domain.repository.StoreRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StoreServiceTest {

    @Mock
    private StoreRepository repository;

    @InjectMocks
    private StoreService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var entity = service.create(new com.deepcommerce.store.domain.entity.Store());
        assertThat(entity).isNotNull();
    }
}
