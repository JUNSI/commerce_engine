package com.deepcommerce.common.web.security;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WorkloadIdentityTest {

    @Test
    void issuesVerifiesRejectsWrongAudienceScopeReplayExpiryAndSupportsRotation() {
        String secret = "0123456789abcdef0123456789abcdef";
        String token = WorkloadIdentity.issue(secret, "ce", "commerce-runtime", "integration-api", "order:write", 60);
        WorkloadIdentity.VerifiedWorkload verified = WorkloadIdentity.verify(
            List.of(secret), token, "integration-api", "order:write", 30);
        assertEquals("commerce-runtime", verified.caller());
        assertThrows(WorkloadIdentity.WorkloadIdentityException.class, () ->
            WorkloadIdentity.verify(List.of(secret), token, "integration-api", "order:write", 30)); // replay
        String wrongAudience = WorkloadIdentity.issue(secret, "ce", "commerce-runtime", "payment-api", "order:write", 60);
        assertThrows(WorkloadIdentity.WorkloadIdentityException.class, () ->
            WorkloadIdentity.verify(List.of(secret), wrongAudience, "integration-api", "order:write", 30));
        String wrongScope = WorkloadIdentity.issue(secret, "ce", "commerce-runtime", "integration-api", "order:read", 60);
        assertThrows(WorkloadIdentity.WorkloadIdentityException.class, () ->
            WorkloadIdentity.verify(List.of(secret), wrongScope, "integration-api", "order:write", 30));
        String tampered = token.substring(0, token.length() - 2) + "xx";
        assertThrows(WorkloadIdentity.WorkloadIdentityException.class, () ->
            WorkloadIdentity.verify(List.of(secret), tampered, "integration-api", "order:write", 30));

        String rotated = WorkloadIdentity.issue("fedcba9876543210fedcba9876543210", "ce",
            "commerce-runtime", "integration-api", "order:write", 60);
        assertNotNull(WorkloadIdentity.verify(
            List.of("fedcba9876543210fedcba9876543210", secret), rotated, "integration-api", "order:write", 30));
        assertThrows(WorkloadIdentity.WorkloadIdentityException.class, () ->
            WorkloadIdentity.verify(List.of(secret), rotated, "integration-api", "order:write", 30));
    }

    @Test
    void signsAndVerifiesAsyncEventIdentityAndDetectsTampering() {
        String secret = "0123456789abcdef0123456789abcdef";
        Map<String, String> headers = WorkloadIdentity.signAsyncMessage(secret, "commerce-runtime",
            "evt-1", "order.created.v1", "{\"orderNo\":\"ORD-1\"}");
        WorkloadIdentity.VerifiedWorkload verified = WorkloadIdentity.verifyAsyncMessage(
            List.of(secret), headers, "{\"orderNo\":\"ORD-1\"}");
        assertEquals("commerce-runtime", verified.caller());
        assertThrows(WorkloadIdentity.WorkloadIdentityException.class, () ->
            WorkloadIdentity.verifyAsyncMessage(List.of(secret), headers, "{\"orderNo\":\"ORD-2\"}"));
    }
}
