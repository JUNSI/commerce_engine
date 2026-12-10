package com.deepcommerce.compliance.adapter.grpc;

import com.deepcommerce.compliance.application.service.ComplianceCheckService;
import com.deepcommerce.compliance.domain.entity.ComplianceRule;
import com.deepcommerce.compliance.domain.repository.ComplianceRuleRepository;
import com.deepcommerce.proto.compliance.ComplianceRuleAdminServiceGrpc;
import com.deepcommerce.proto.compliance.CreateComplianceRuleRequest;
import com.deepcommerce.proto.compliance.DeleteComplianceRuleRequest;
import com.deepcommerce.proto.compliance.DeleteComplianceRuleResponse;
import com.deepcommerce.proto.compliance.GetComplianceRuleRequest;
import com.deepcommerce.proto.compliance.ListComplianceRulesRequest;
import com.deepcommerce.proto.compliance.ListComplianceRulesResponse;
import com.deepcommerce.proto.compliance.UpdateComplianceRuleRequest;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.format.DateTimeFormatter;
import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class ComplianceRuleAdminGrpcService extends ComplianceRuleAdminServiceGrpc.ComplianceRuleAdminServiceImplBase {

    private final ComplianceRuleRepository complianceRuleRepository;
    private final ComplianceCheckService complianceCheckService;
    private static final DateTimeFormatter DTF = DateTimeFormatter.ISO_INSTANT;

    @Override
    public void listComplianceRules(ListComplianceRulesRequest request, StreamObserver<ListComplianceRulesResponse> responseObserver) {
        try {
            Pageable pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            List<ComplianceRule> rules = complianceCheckService.listRules(null, request.getActive());
            Page<ComplianceRule> page = toPage(rules, pr);
            ListComplianceRulesResponse.Builder builder = ListComplianceRulesResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(r -> builder.addRules(toProto(r)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list compliance rules", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getComplianceRule(GetComplianceRuleRequest request, StreamObserver<com.deepcommerce.proto.compliance.ComplianceRule> responseObserver) {
        try {
            ComplianceRule rule = complianceRuleRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Compliance rule not found: " + request.getId()));
            responseObserver.onNext(toProto(rule));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get compliance rule", e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createComplianceRule(CreateComplianceRuleRequest request, StreamObserver<com.deepcommerce.proto.compliance.ComplianceRule> responseObserver) {
        try {
            ComplianceRule rule = complianceCheckService.createRule(
                    request.getName(),
                    request.getRuleType(),
                    request.getConditionExpr(),
                    request.getAction(),
                    request.getActive()
            );
            responseObserver.onNext(toProto(rule));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create compliance rule", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateComplianceRule(UpdateComplianceRuleRequest request, StreamObserver<com.deepcommerce.proto.compliance.ComplianceRule> responseObserver) {
        try {
            ComplianceRule rule = complianceRuleRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Compliance rule not found: " + request.getId()));
            if (!request.getRuleType().isEmpty()) rule.setRuleType(request.getRuleType());
            if (!request.getName().isEmpty()) rule.setRuleCode(request.getName());
            if (!request.getConditionExpr().isEmpty()) rule.setExpression(request.getConditionExpr());
            if (!request.getAction().isEmpty()) rule.setSeverity(request.getAction());
            rule.setActive(request.getActive());
            ComplianceRule saved = complianceRuleRepository.save(rule);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update compliance rule", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void deleteComplianceRule(DeleteComplianceRuleRequest request, StreamObserver<DeleteComplianceRuleResponse> responseObserver) {
        try {
            complianceCheckService.deleteRule(request.getId());
            responseObserver.onNext(DeleteComplianceRuleResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to delete compliance rule", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.compliance.ComplianceRule toProto(ComplianceRule rule) {
        com.deepcommerce.proto.compliance.ComplianceRule.Builder builder = com.deepcommerce.proto.compliance.ComplianceRule.newBuilder()
                .setId(rule.getId() != null ? rule.getId() : 0L)
                .setRuleType(rule.getRuleType() == null ? "" : rule.getRuleType())
                .setName(rule.getRuleCode() == null ? "" : rule.getRuleCode())
                .setConditionExpr(rule.getExpression() == null ? "" : rule.getExpression())
                .setAction(rule.getSeverity() == null ? "" : rule.getSeverity())
                .setActive(rule.getActive() != null ? rule.getActive() : false);
        if (rule.getCreatedAt() != null) {
            builder.setCreatedAt(DTF.format(rule.getCreatedAt()));
        }
        if (rule.getUpdatedAt() != null) {
            builder.setUpdatedAt(DTF.format(rule.getUpdatedAt()));
        }
        return builder.build();
    }

    private <T> Page<T> toPage(List<T> list, Pageable pageable) {
        int total = list.size();
        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), total);
        List<T> content = start >= total ? List.of() : list.subList(start, end);
        return new PageImpl<>(content, pageable, total);
    }
}
