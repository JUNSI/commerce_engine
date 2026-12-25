package com.deepcommerce.adminbff.infrastructure.security;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight admin session registry used to support explicit logout/revocation and
 * session visibility for local/dev deployments. Production OIDC sessions are owned by
 * the IdP; cross-runtime revocation propagation is handled by the revocation services.
 */
@Component
public class AdminSessionRegistry {

    public static class SessionRecord {
        private final String jti;
        private final String subject;
        private final String username;
        private final Instant expiresAt;
        private volatile boolean revoked;
        private volatile String revokedReason;
        private volatile Instant revokedAt;

        SessionRecord(String jti, String subject, String username, Instant expiresAt) {
            this.jti = jti;
            this.subject = subject;
            this.username = username;
            this.expiresAt = expiresAt;
        }

        public String jti() { return jti; }
        public String subject() { return subject; }
        public String username() { return username; }
        public Instant expiresAt() { return expiresAt; }
        public boolean revoked() { return revoked; }
        public String revokedReason() { return revokedReason; }
        public Instant revokedAt() { return revokedAt; }
    }

    private final Map<String, SessionRecord> sessions = new ConcurrentHashMap<>();

    public void register(String jti, String subject, String username, Instant expiresAt) {
        if (jti == null || jti.isBlank()) return;
        sessions.putIfAbsent(jti, new SessionRecord(jti, subject, username, expiresAt));
        cleanup();
    }

    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) return false;
        SessionRecord record = sessions.get(jti);
        return record != null && record.revoked;
    }

    public boolean revoke(String jti, String reason) {
        if (jti == null || jti.isBlank()) return false;
        SessionRecord record = sessions.get(jti);
        if (record == null) return false;
        record.revoked = true;
        record.revokedReason = reason;
        record.revokedAt = Instant.now();
        return true;
    }

    public int revokeByUsername(String username, String reason) {
        if (username == null || username.isBlank()) return 0;
        int revoked = 0;
        for (SessionRecord record : sessions.values()) {
            if (record.revoked) continue;
            if (username.equalsIgnoreCase(record.username) || username.equalsIgnoreCase(record.subject)) {
                record.revoked = true;
                record.revokedReason = reason;
                record.revokedAt = Instant.now();
                revoked++;
            }
        }
        return revoked;
    }

    public List<Map<String, Object>> list(String subject) {
        cleanup();
        List<Map<String, Object>> out = new ArrayList<>();
        List<SessionRecord> records = new ArrayList<>(sessions.values());
        records.sort(Comparator.comparing(SessionRecord::jti));
        for (SessionRecord record : records) {
            if (subject != null && !subject.equals(record.subject)) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("jti", record.jti);
            row.put("subject", record.subject);
            row.put("username", record.username);
            row.put("expiresAt", record.expiresAt);
            row.put("revoked", record.revoked);
            row.put("revokedAt", record.revokedAt);
            row.put("revokedReason", record.revokedReason);
            out.add(row);
        }
        return out;
    }

    private void cleanup() {
        Instant now = Instant.now();
        sessions.entrySet().removeIf(e -> e.getValue().expiresAt != null && e.getValue().expiresAt.isBefore(now));
    }
}
