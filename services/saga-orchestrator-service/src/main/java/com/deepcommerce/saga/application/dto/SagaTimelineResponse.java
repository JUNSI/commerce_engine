package com.deepcommerce.saga.application.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Data
@Builder
public class SagaTimelineResponse {
    private String sagaId;
    private String sagaType;
    private String status;
    private List<TimelineEvent> events;

    @Data
    @Builder
    public static class TimelineEvent {
        private LocalDateTime timestamp;
        private String type;
        private String description;
        private String stepName;
        private String status;
    }
}
