package com.deepcommerce.common.web.aspect;

import com.deepcommerce.platform.idempotency.IdempotencyKey;
import com.deepcommerce.platform.idempotency.IdempotencyRecord;
import com.deepcommerce.platform.idempotency.IdempotencyRecordRepository;
import com.deepcommerce.platform.idempotency.Idempotent;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Method;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Idempotency aspect that intercepts {@link Idempotent} annotated methods.
 *
 * <p>Flow:
 * <ol>
 *   <li>Extract Idempotency-Key header (mandatory for write methods if enforceHeader=true).</li>
 *   <li>Check idempotency_records table.</li>
 *   <li>If exists and completed → return cached response (replay).</li>
 *   <li>If exists and in-flight → throw 409 CONFLICT (retry after).</li>
 *   <li>If not exists → insert in-flight record, proceed method, store response.</li>
 * </ol>
 */
@Slf4j
@Aspect
@Component
@Order(-100) // Run before transactional advice
@ConditionalOnBean(IdempotencyRecordRepository.class)
@RequiredArgsConstructor
public class IdempotencyAspect {

    public static final String HEADER_NAME = "Idempotency-Key";

    private final IdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;

    @Around("@annotation(com.deepcommerce.platform.idempotency.Idempotent)")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        Idempotent anno = method.getAnnotation(Idempotent.class);

        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
        String idempotencyKey = request.getHeader(HEADER_NAME);
        String httpMethod = request.getMethod();
        String path = request.getRequestURI();

        // Enforce header on write methods
        if (anno.enforceHeader() && isWriteMethod(httpMethod) && !IdempotencyKey.isValid(idempotencyKey)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Idempotency-Key header is required for " + httpMethod + " requests");
        }

        // Skip idempotency for read methods when key is absent
        if (!IdempotencyKey.isValid(idempotencyKey)) {
            return joinPoint.proceed();
        }

        String fingerprint = httpMethod + " " + path;
        Optional<IdempotencyRecord> existing = repository.findByIdempotencyKey(idempotencyKey);

        if (existing.isPresent()) {
            IdempotencyRecord record = existing.get();
            if (Boolean.TRUE.equals(record.getInFlight())) {
                log.warn("Idempotency key {} is still in-flight", idempotencyKey);
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Request with Idempotency-Key " + idempotencyKey + " is already in progress");
            }
            log.info("Idempotency replay for key {} → HTTP {}", idempotencyKey, record.getResponseStatus());
            return replay(record, method);
        }

        // First invocation: create in-flight record
        IdempotencyRecord record = new IdempotencyRecord();
        record.setIdempotencyKey(idempotencyKey);
        record.setRequestFingerprint(fingerprint);
        record.setTtlMinutes(anno.ttlMinutes());
        record.setInFlight(true);
        record.setExpiresAt(Instant.now().plus(anno.ttlMinutes(), ChronoUnit.MINUTES));
        repository.save(record);

        Object result;
        try {
            result = joinPoint.proceed();
        } catch (Exception e) {
            // Do not cache failures; remove in-flight so client can retry
            repository.delete(record);
            throw e;
        }

        // Store successful response
        int status = 200;
        String payload;
        if (result instanceof ResponseEntity<?> re) {
            status = re.getStatusCodeValue();
            payload = serialize(re.getBody());
        } else {
            payload = serialize(result);
        }

        record.setInFlight(false);
        record.setResponsePayload(payload);
        record.setResponseStatus(status);
        record.setUpdatedAt(Instant.now());
        repository.save(record);

        return result;
    }

    private Object replay(IdempotencyRecord record, Method method) {
        if (record.getResponsePayload() == null) {
            return null;
        }
        Class<?> returnType = method.getReturnType();
        if (returnType == ResponseEntity.class) {
            HttpStatus status = HttpStatus.valueOf(record.getResponseStatus() != null ? record.getResponseStatus() : 200);
            Object body = deserialize(record.getResponsePayload(), Object.class);
            return ResponseEntity.status(status).body(body);
        }
        return deserialize(record.getResponsePayload(), returnType);
    }

    private String serialize(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            log.warn("Failed to serialize idempotency response", e);
            return "{}";
        }
    }

    private Object deserialize(String json, Class<?> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            log.warn("Failed to deserialize idempotency response", e);
            return null;
        }
    }

    private boolean isWriteMethod(String method) {
        return "POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method) || "DELETE".equals(method);
    }
}
