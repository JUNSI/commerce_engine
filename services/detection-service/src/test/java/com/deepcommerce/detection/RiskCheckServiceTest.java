package com.deepcommerce.detection;

import com.deepcommerce.detection.application.service.RiskCheckService;
import com.deepcommerce.detection.domain.repository.DetectionRuleRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RiskCheckServiceTest {

    @Mock
    private DetectionRuleRepository repository;

    @InjectMocks
    private RiskCheckService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var entity = service.createRule("RULE001", "amount>1000", "BLOCK", 100, 1, true);
        assertThat(entity).isNotNull();
        assertThat(entity.getName()).isEqualTo("RULE001");
        assertThat(entity.getConditionExpr()).isEqualTo("amount>1000");
        assertThat(entity.getScore()).isEqualTo(100);
    }
}
