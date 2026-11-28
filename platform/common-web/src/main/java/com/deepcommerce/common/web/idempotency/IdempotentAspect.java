package com.deepcommerce.common.web.idempotency;

import com.deepcommerce.platform.idempotency.IdempotencyRecord;
import com.deepcommerce.platform.idempotency.IdempotencyRecordRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Slf4j
@Aspect
@Component
@ConditionalOnBean(IdempotencyRecordRepository.class)
@RequiredArgsConstructor
public class IdempotentAspect {

    private final IdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;

    @Around("@annotation(idempotent)")
    public Object around(ProceedingJoinPoint pjp, Idempotent idempotent) throws Throwable {
        String key = IdempotencyKeyExtractor.extract();
        if (key == null || key.isBlank()) {
            // No idempotency key → proceed normally (caller may enforce mandatory header elsewhere)
            return pjp.proceed();
        }

        var existing = repository.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            IdempotencyRecord record = existing.get();
            if (Boolean.TRUE.equals(record.getInFlight())) {
                log.warn("Idempotency key in-flight: {}", key);
                throw new IdempotencyConflictException("Request with Idempotency-Key is already in progress");
            }
            // Replay: return stored response
            log.debug("Idempotency replay for key: {}", key);
            setReplayHeader();
            return rebuildResponse(record);
        }

        // Create in-flight record
        IdempotencyRecord record = new IdempotencyRecord();
        record.setIdempotencyKey(key);
        record.setTtlMinutes(idempotent.ttlMinutes());
        record.setInFlight(true);
        record.setExpiresAt(Instant.now().plus(idempotent.ttlMinutes(), ChronoUnit.MINUTES));
        repository.save(record);

        Object result;
        try {
            result = pjp.proceed();
        } catch (Throwable t) {
            // Remove in-flight record on failure so client can retry
            repository.delete(record);
            throw t;
        }

        // Store result
        int status = extractStatus(result);
        String payload = serializeResult(result);
        repository.complete(key, payload, status, Instant.now());
        return result;
    }

    private void setReplayHeader() {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            HttpServletResponse response = attrs.getResponse();
            if (response != null) {
                response.setHeader(IdempotencyKeyExtractor.REPLAY_HEADER, "true");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Object rebuildResponse(IdempotencyRecord record) {
        if (record.getResponsePayload() == null) {
            return ResponseEntity.status(record.getResponseStatus() != null ? record.getResponseStatus() : 200).build();
        }
        try {
            Object body = objectMapper.readValue(record.getResponsePayload(), Object.class);
            return ResponseEntity.status(record.getResponseStatus() != null ? record.getResponseStatus() : 200).body(body);
        } catch (Exception e) {
            return ResponseEntity.status(record.getResponseStatus() != null ? record.getResponseStatus() : 200)
                    .body(record.getResponsePayload());
        }
    }

    private int extractStatus(Object result) {
        if (result instanceof ResponseEntity<?> re) {
            return re.getStatusCode().value();
        }
        return HttpStatus.OK.value();
    }

    private String serializeResult(Object result) {
        try {
            if (result instanceof ResponseEntity<?> re && re.getBody() != null) {
                return objectMapper.writeValueAsString(re.getBody());
            }
            return objectMapper.writeValueAsString(result);
        } catch (Exception e) {
            return String.valueOf(result);
        }
    }
}
