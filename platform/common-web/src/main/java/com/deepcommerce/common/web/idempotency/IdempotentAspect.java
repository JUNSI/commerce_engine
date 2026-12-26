package com.deepcommerce.common.web.idempotency;

import com.deepcommerce.platform.idempotency.IdempotencyRecord;
import com.deepcommerce.platform.idempotency.IdempotencyRecordRepository;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.result.Result;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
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
    private final PlatformTransactionManager transactions;

    @Around("@annotation(idempotent)")
    public Object around(ProceedingJoinPoint pjp, Idempotent idempotent) throws Throwable {
        String key = IdempotencyKeyExtractor.extract();
        if (key == null || key.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing Idempotency-Key");
        }
        Method method = ((MethodSignature) pjp.getSignature()).getMethod();
        String fingerprint = fingerprint(pjp, key);
        try {
            return new TransactionTemplate(transactions).execute(status -> {
                try {
                    return execute(pjp, idempotent, key, method, fingerprint);
                } catch (RuntimeException | Error e) {
                    throw e;
                } catch (Throwable e) {
                    throw new java.lang.reflect.UndeclaredThrowableException(e);
                }
            });
        } catch (java.lang.reflect.UndeclaredThrowableException e) {
            throw e.getCause();
        }
    }

    private String fingerprint(ProceedingJoinPoint pjp, String key) throws Exception {
        var attrs = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
        var request = attrs.getRequest();
        var scope = TransactionScopeContext.get().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing verified scope"));
        var principal = request.getUserPrincipal();
        String authorization = request.getHeader("Authorization");
        if (principal == null && (authorization == null || authorization.isBlank())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing caller binding");
        }
        // Scope comes from the upstream identity filter. Header values only restrict reuse further.
        var args = Arrays.stream(pjp.getArgs())
                .filter(arg -> !(arg instanceof HttpServletRequest || arg instanceof HttpServletResponse))
                .toList();
        byte[] encoded = objectMapper.writeValueAsBytes(Arrays.asList(
                key, request.getMethod(), request.getRequestURI(), request.getQueryString(), scope,
                principal == null ? null : principal.getName(), authorization,
                request.getHeader("X-Channel"), request.getHeader("X-CE-Customer-Id"),
                request.getHeader("X-CE-Session-Id"), request.getHeader("X-CE-Store-Id"), args));
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encoded));
    }

    private Object execute(ProceedingJoinPoint pjp, Idempotent idempotent, String key,
                           Method method, String fingerprint) throws Throwable {
        var existing = repository.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            IdempotencyRecord record = existing.get();
            if (!fingerprint.equals(record.getRequestFingerprint())) {
                throw new IdempotencyConflictException("Idempotency-Key belongs to another request");
            }
            if (Boolean.TRUE.equals(record.getInFlight())) {
                throw new IdempotencyConflictException("Request with Idempotency-Key is already in progress");
            }
            Object replay = rebuildResponse(record, method);
            setReplayHeader();
            return replay;
        }

        // Create in-flight record
        IdempotencyRecord record = new IdempotencyRecord();
        record.setIdempotencyKey(key);
        record.setRequestFingerprint(fingerprint);
        record.setTtlMinutes(idempotent.ttlMinutes());
        record.setInFlight(true);
        record.setExpiresAt(Instant.now().plus(idempotent.ttlMinutes(), ChronoUnit.MINUTES));
        try {
            repository.saveAndFlush(record);
        } catch (org.springframework.dao.DataIntegrityViolationException collision) {
            throw new IdempotencyConflictException("Cannot reserve Idempotency-Key");
        }
        Object result = pjp.proceed();
        int status = extractStatus(result);
        Object body = result instanceof ResponseEntity<?> response ? response.getBody() : result;
        String payload = objectMapper.writeValueAsString(body);
        if (repository.complete(key, payload, status, Instant.now()) != 1) {
            throw new IllegalStateException("Idempotency receipt not persisted");
        }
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

    private Object rebuildResponse(IdempotencyRecord record, Method method) throws Exception {
        var type = objectMapper.constructType(method.getGenericReturnType());
        boolean entity = type.hasRawClass(ResponseEntity.class);
        var bodyType = entity ? type.containedTypeOrUnknown(0) : type;
        String json = record.getResponsePayload();
        if (json == null || record.getResponseStatus() == null) {
            throw new IdempotencyConflictException("Incomplete idempotency receipt");
        }
        Object body;
        if (bodyType.hasRawClass(Result.class)) {
            var envelope = objectMapper.readTree(json);
            if (!envelope.isObject() || envelope.hasNonNull("code")
                    || (!envelope.has("data") && !envelope.has("traceId"))) {
                throw new IdempotencyConflictException("Invalid success receipt");
            }
            Object data = objectMapper.convertValue(envelope.get("data"), bodyType.containedTypeOrUnknown(0));
            body = Result.ok(data, envelope.path("traceId").asText(null));
        } else {
            body = objectMapper.readValue(json, bodyType);
        }
        return entity ? ResponseEntity.status(record.getResponseStatus()).body(body) : body;
    }

    private int extractStatus(Object result) {
        if (result instanceof ResponseEntity<?> re) {
            return re.getStatusCode().value();
        }
        return HttpStatus.OK.value();
    }
}
