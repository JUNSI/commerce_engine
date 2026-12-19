package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.compliance.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class ComplianceRuleAdminClient {

    @GrpcClient("compliance-service")
    private ComplianceRuleAdminServiceGrpc.ComplianceRuleAdminServiceBlockingStub complianceRuleStub;

    public List<ComplianceRule> listComplianceRules(int page, int size, boolean active) {
        try {
            ListComplianceRulesRequest req = ListComplianceRulesRequest.newBuilder()
                    .setPage(page)
                    .setSize(size)
                    .setActive(active)
                    .build();
            return complianceRuleStub.listComplianceRules(req).getRulesList();
        } catch (Exception e) {
            log.warn("Failed to list compliance rules: {}", e.getMessage());
            throw new IllegalStateException("Legacy compliance rule read service is unavailable");
        }
    }

    public ComplianceRule getComplianceRule(Long id) {
        try {
            GetComplianceRuleRequest req = GetComplianceRuleRequest.newBuilder().setId(id).build();
            return complianceRuleStub.getComplianceRule(req);
        } catch (Exception e) {
            log.warn("Failed to get compliance rule: {}", e.getMessage());
            return null;
        }
    }

    public ComplianceRule createComplianceRule(CreateComplianceRuleRequest req) {
        try {
            return complianceRuleStub.createComplianceRule(req);
        } catch (Exception e) {
            log.warn("Failed to create compliance rule: {}", e.getMessage());
            return null;
        }
    }

    public ComplianceRule updateComplianceRule(UpdateComplianceRuleRequest req) {
        try {
            return complianceRuleStub.updateComplianceRule(req);
        } catch (Exception e) {
            log.warn("Failed to update compliance rule: {}", e.getMessage());
            return null;
        }
    }

    public boolean deleteComplianceRule(Long id) {
        try {
            DeleteComplianceRuleRequest req = DeleteComplianceRuleRequest.newBuilder().setId(id).build();
            return complianceRuleStub.deleteComplianceRule(req).getSuccess();
        } catch (Exception e) {
            log.warn("Failed to delete compliance rule: {}", e.getMessage());
            return false;
        }
    }
}
