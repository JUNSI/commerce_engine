package com.deepcommerce.saga.application;

import com.deepcommerce.saga.domain.SagaStep;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class PlaceOrderSagaDefinition implements SagaDefinition {

    @Override
    public String getType() {
        return "place_order";
    }

    @Override
    public List<StepDef> getSteps() {
        return List.of(
            StepDef.builder()
                .name("create_order")
                .service("order-service")
                .action("CreateDraftOrder")
                .compensateAction("CancelDraft")
                .description("Step 1: 创建草稿订单")
                .build(),
            StepDef.builder()
                .name("compliance_check")
                .service("compliance-service")
                .action("ComplianceCheck")
                .compensateAction(null)
                .description("Step 2: 合规预检（跨区域销售/限购/黑名单）")
                .build(),
            StepDef.builder()
                .name("detection_evaluate")
                .service("detection-service")
                .action("RiskEvaluate")
                .compensateAction(null)
                .description("Step 3: 风控检测评分")
                .build(),
            StepDef.builder()
                .name("inventory_reserve")
                .service("inventory-service")
                .action("Reserve")
                .compensateAction("Release")
                .description("Step 4: 库存预留")
                .build(),
            StepDef.builder()
                .name("payment_create")
                .service("payment-service")
                .action("Create")
                .compensateAction("Close")
                .description("Step 5: 创建支付")
                .build(),
            StepDef.builder()
                .name("order_confirm")
                .service("order-service")
                .action("Confirm")
                .compensateAction("CancelDraft")
                .description("Step 6: 确认订单（DRAFT → CONFIRMED）")
                .build()
        );
    }

    @Override
    public List<SagaStep> buildSteps(Map<String, Object> payload) {
        List<StepDef> defs = getSteps();
        List<SagaStep> steps = new ArrayList<>();
        for (int i = 0; i < defs.size(); i++) {
            StepDef def = defs.get(i);
            SagaStep step = new SagaStep();
            step.setStepName(def.getName());
            step.setStepOrder(i);
            step.setServiceName(def.getService());
            step.setActionType(def.getAction());
            step.setCompensateAction(def.getCompensateAction());
            step.setStatus("PENDING");
            step.setAsync(def.getAsync() != null ? def.getAsync() : false);
            steps.add(step);
        }
        return steps;
    }
}
