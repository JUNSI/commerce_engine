package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.configuration.application.service.ApprovalAuthority.Operation;
import com.deepcommerce.configuration.application.service.ApprovalService;
import com.deepcommerce.configuration.domain.entity.ApprovalInstance;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("management-api & !management-worker")
@ConditionalOnProperty(prefix = "ce.configuration-drafts", name = {"http.enabled", "approvals.enabled"}, havingValue = "true")
@Import({ApprovalService.class, ManagementApprovalAuthority.class})
@RequestMapping("/internal/management/configuration-drafts/{id}/approvals")
class ManagementApprovalEndpoint extends DraftHttpSupport {
    private final ApprovalService approvals;

    ManagementApprovalEndpoint(ApprovalService approvals, ObjectMapper mapper) {
        super(mapper);
        this.approvals = approvals;
    }

    record Submit(JsonNode expectedVersion, String reason) {}
    record Decision(JsonNode expectedStep, String action, String delegatee, String comment) {}
    record Receipt(String number, String status, int currentStep, int totalSteps) {
        static Receipt of(ApprovalInstance approval) {
            return new Receipt(approval.getInstanceNo(), approval.getStatus(),
                    approval.getCurrentStep(), approval.getTotalSteps());
        }
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Result<Receipt>> submit(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel,
            @PathVariable("id") long id, HttpServletRequest request) {
        requireAdmin(channel);
        requirePositive(id);
        var command = body(request, Submit.class);
        var version = command.expectedVersion();
        if (version == null || !version.isIntegralNumber() || !version.canConvertToLong()
                || version.longValue() < 0) throw invalid();
        return result(HttpStatus.CREATED, Receipt.of(
                approvals.submit(authorization, id, version.longValue(), command.reason())));
    }

    @PostMapping(path = "/{number}/decisions", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Result<Receipt>> decide(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "X-Channel", required = false) String channel,
            @PathVariable("id") long id, @PathVariable("number") String number, HttpServletRequest request) {
        requireAdmin(channel);
        requirePositive(id);
        var command = body(request, Decision.class);
        var step = command.expectedStep();
        if (step == null || !step.isIntegralNumber() || !step.canConvertToInt()
                || step.intValue() < 0 || command.action() == null) throw invalid();
        var action = switch (command.action()) {
            case "APPROVE" -> Operation.APPROVE;
            case "REJECT" -> Operation.REJECT;
            case "DELEGATE" -> Operation.DELEGATE;
            default -> throw invalid();
        };
        if ((action == Operation.DELEGATE) != (command.delegatee() != null)) throw invalid();
        return result(HttpStatus.OK, Receipt.of(approvals.decide(authorization, id, number,
                step.intValue(), action, command.delegatee(), command.comment())));
    }
}
