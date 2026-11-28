package com.deepcommerce.saga.application.dto;

import lombok.Builder;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
@Builder
public class SagaDryRunResponse {
    private boolean canProceed;
    private List<DryRunStep> predictedSteps;
    private List<DryRunRisk> risks;

    @Data
    @Builder
    public static class DryRunStep {
        private int stepIndex;
        private String service;
        private String action;
        private String description;
    }

    @Data
    @Builder
    public static class DryRunRisk {
        private String step;
        private String level;
        private String message;
    }
}
