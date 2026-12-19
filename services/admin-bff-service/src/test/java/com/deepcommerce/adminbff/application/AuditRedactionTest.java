package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.adapter.web.AuthController;
import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuditRedactionTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SensitiveDataRedactor redactor = new SensitiveDataRedactor(objectMapper);

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void redactorScrubsSecretsJwtCookiesAndPiiRecursively() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("password", "P@ssw0rd!");
        nested.put("accessToken", "plain-token-value");
        nested.put("Authorization", "Bearer abc.def.ghi");
        nested.put("cookie", "JSESSIONID=12345");
        nested.put("jwt", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ1MSJ9.signaturevalue");
        nested.put("note", "token=topsecret");
        List<Map<String, Object>> items = List.of(Map.of(
                "email", "user@example.com",
                "mobile", "13800138000",
                "orderNo", "ORD-1"));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("nested", nested);
        payload.put("items", items);
        payload.put("orderNo", "ORD-1001");

        String redacted = redactor.redactObject(payload);

        assertFalse(redacted.contains("P@ssw0rd!"), redacted);
        assertFalse(redacted.contains("plain-token-value"), redacted);
        assertFalse(redacted.contains("abc.def.ghi"), redacted);
        assertFalse(redacted.contains("JSESSIONID=12345"), redacted);
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiJ9"), redacted);
        assertFalse(redacted.contains("topsecret"), redacted);
        assertFalse(redacted.contains("user@example.com"), redacted);
        assertFalse(redacted.contains("13800138000"), redacted);
        assertTrue(redacted.contains("[REDACTED]"), redacted);
        assertTrue(redacted.contains("ORD-1001"), redacted);
        assertTrue(redacted.contains("ORD-1"), redacted);
    }

    @Test
    void auditServiceRedactsManualSnapshotsBeforePersisting() {
        AuditLogRepository repository = mock(AuditLogRepository.class);
        AuditService auditService = new AuditService(repository, redactor);

        auditService.recordAction("AUTH", "u1", "UPDATE",
                "admin", "SUCCESS",
                "{\"password\":\"plain\",\"note\":\"Bearer abc.def.ghi\"}",
                "{\"token\":\"jwt-token-value\",\"status\":\"OK\"}");

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(repository).save(captor.capture());
        AuditLog saved = captor.getValue();
        assertFalse(saved.getBeforeSnapshot().contains("plain"));
        assertFalse(saved.getBeforeSnapshot().contains("abc.def.ghi"));
        assertFalse(saved.getAfterSnapshot().contains("jwt-token-value"));
        assertTrue(saved.getBeforeSnapshot().contains("[REDACTED]"));
        assertTrue(saved.getAfterSnapshot().contains("OK"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void auditAspectNeverPersistsRawRequestOrResponseSecrets() throws Throwable {
        AuditService auditService = mock(AuditService.class);
        SiemAuditForwarder siem = mock(SiemAuditForwarder.class);
        AuditAspect aspect = new AuditAspect(auditService, redactor, siem);

        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getDeclaringType()).thenReturn(AuditRedactionTest.class);
        when(signature.getName()).thenReturn("updateSomething");
        when(joinPoint.getSignature()).thenReturn(signature);
        Map<String, Object> args = Map.of(
                "username", "admin",
                "password", "super-secret-password",
                "nested", Map.of("accessToken", "raw-access-token"));
        when(joinPoint.getArgs()).thenReturn(new Object[]{args});
        Map<String, Object> result = Map.of(
                "success", true,
                "token", "issued-jwt-token-value",
                "authorization", "Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhZG1pbiJ9.signature");
        when(joinPoint.proceed()).thenReturn(result);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/admin/api/v1/something");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        aspect.auditAround(joinPoint);

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditService).record(captor.capture());
        AuditLog saved = captor.getValue();
        String combined = saved.getBeforeSnapshot() + "|" + saved.getAfterSnapshot();
        assertFalse(combined.contains("super-secret-password"), combined);
        assertFalse(combined.contains("raw-access-token"), combined);
        assertFalse(combined.contains("issued-jwt-token-value"), combined);
        assertFalse(combined.contains("eyJhbGciOiJIUzI1NiJ9"), combined);
        assertTrue(combined.contains("[REDACTED]"), combined);
    }

    @Test
    void auditAspectSkipsLoginEndpointEntirely() throws Throwable {
        AuditService auditService = mock(AuditService.class);
        SiemAuditForwarder siem = mock(SiemAuditForwarder.class);
        AuditAspect aspect = new AuditAspect(auditService, redactor, siem);

        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getDeclaringType()).thenReturn(AuthController.class);
        when(signature.getName()).thenReturn("login");
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getArgs()).thenReturn(new Object[]{Map.of("username", "admin", "password", "p@ss")});
        when(joinPoint.proceed()).thenReturn(Map.of("token", "raw.jwt.token"));

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/admin/api/v1/auth/login");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        Object result = aspect.auditAround(joinPoint);
        assertNotNull(result);
        verify(joinPoint).proceed();
        verifyNoInteractions(auditService);
    }
}
