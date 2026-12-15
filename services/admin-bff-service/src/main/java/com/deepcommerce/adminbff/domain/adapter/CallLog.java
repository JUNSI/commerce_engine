package com.deepcommerce.adminbff.domain.adapter;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/** Technical metrics only. Historical bodies, request IDs and errors are deliberately not mapped. */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "call_logs")
public class CallLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "adapter_vendor", nullable = false, length = 64)
    private String adapterVendor;

    @Column(name = "adapter_type", nullable = false, length = 32)
    private String adapterType;

    @Convert(converter = VerbConverter.class)
    @Column(name = "method", length = 64)
    private String method;

    @Column(name = "status", length = 32)
    private String status;

    @Column(name = "duration_ms")
    private Integer durationMs;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public static CallLog metric(String vendor, String type, String method, boolean success, long durationMs) {
        var log = new CallLog();
        log.adapterVendor = vendor;
        log.adapterType = type;
        log.method = verb(method);
        log.status = success ? "SUCCESS" : "FAILED";
        log.durationMs = (int) Math.max(0, Math.min(Integer.MAX_VALUE, durationMs));
        return log;
    }

    private static String verb(String method) {
        if (method == null) return "UNKNOWN";
        int separator = method.indexOf(' ');
        String verb = separator < 0 ? method : method.substring(0, separator);
        return switch (verb) {
            case "GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS" -> verb;
            default -> "UNKNOWN";
        };
    }

    @Converter
    public static class VerbConverter implements AttributeConverter<String, String> {
        @Override public String convertToDatabaseColumn(String value) { return verb(value); }
        @Override public String convertToEntityAttribute(String value) { return verb(value); }
    }
}
