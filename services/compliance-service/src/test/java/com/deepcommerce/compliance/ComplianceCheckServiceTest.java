package com.deepcommerce.compliance;

import com.deepcommerce.compliance.application.service.ComplianceCheckService;
import com.deepcommerce.compliance.domain.repository.ComplianceRuleRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ComplianceCheckServiceTest {

    @Mock
    private ComplianceRuleRepository repository;

    @InjectMocks
    private ComplianceCheckService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var entity = service.createRule("RULE001", "AGE", "age<18", "BLOCK", true);
        assertThat(entity).isNotNull();
        assertThat(entity.getRuleCode()).isEqualTo("RULE001");
        assertThat(entity.getExpression()).isEqualTo("age<18");
        assertThat(entity.getActive()).isTrue();
    }
}
