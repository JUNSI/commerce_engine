package com.deepcommerce.platform.security.audit;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Standard 8-field audit payload.
 */
@Data
@Builder
public class AuditFields {
    private String who;
    private String what;
    private LocalDateTime when;
    private String target;
    private String before;
    private String after;
    private String result;
    private String traceId;
}
