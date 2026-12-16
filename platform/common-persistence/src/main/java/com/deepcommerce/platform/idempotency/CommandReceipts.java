package com.deepcommerce.platform.idempotency;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Local writes only. Authorization must be checked even when the result will be replayed. */
public final class CommandReceipts {
    private static final String KEY = " WHERE tenant_id=? AND actor_digest=? AND command_name=? AND request_key=?";
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public CommandReceipts(JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.transactions = new TransactionTemplate(manager);
    }

    public record Result(String reference, boolean replayed) {}

    /** Identity and operation come from the owning service, never from request body fields. */
    public Result execute(TransactionScope granted, String issuer, String kind, String subject,
                          String operation, String key, byte[] canonicalRequest, Supplier<String> work) {
        if (granted == null || !identifier(granted.getTenantId()) || !identifier(granted.getMaisonId())
                || !identifier(granted.getMarketId()) || !identifier(granted.getSellingEntityId())
                || issuer == null || issuer.isBlank() || kind == null || kind.isBlank()
                || subject == null || subject.isBlank()) throw new DcException(DcErrorCode.FORBIDDEN);
        if (!identifier(operation) || canonicalRequest == null || canonicalRequest.length != 32) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        byte[] actor = digest("actor-v1", issuer, kind, subject);
        byte[] request = digest("request-v1", granted.getMaisonId(), granted.getMarketId(),
                granted.getSellingEntityId(), java.util.HexFormat.of().formatHex(canonicalRequest));
        byte[] requestKey = parseKey(key);
        return transactions.execute(status -> run(granted.getTenantId(), actor, operation, requestKey, request, work));
    }

    private Result run(String tenant, byte[] actor, String operation, byte[] key, byte[] request, Supplier<String> work) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !TransactionSynchronizationManager.hasResource(Objects.requireNonNull(jdbc.getDataSource()))) {
            throw new IllegalStateException("Command receipt requires the business datasource transaction");
        }
        byte[] claim = bytes(UUID.randomUUID());
        // The unique key serializes contenders. The locking read sees the winner's commit
        // even if this transaction already has an older consistent read snapshot.
        jdbc.update("""
                INSERT INTO scoped_command_receipt
                    (tenant_id, actor_digest, command_name, request_key, request_digest, claim_id, state)
                VALUES (?,?,?,?,?,?,'PENDING')
                ON DUPLICATE KEY UPDATE command_name=command_name
                """, tenant, actor, operation, key, request, claim);
        var receipt = jdbc.queryForObject("SELECT request_digest,claim_id,state,result_ref FROM scoped_command_receipt"
                        + KEY + " FOR UPDATE", (row, index) -> new Receipt(row.getBytes(1), row.getBytes(2),
                        row.getString(3), row.getString(4)), tenant, actor, operation, key);
        if (receipt == null) throw unavailable();
        if (!MessageDigest.isEqual(request, receipt.digest())) throw new DcException(DcErrorCode.CONFLICT);
        if ("COMPLETED".equals(receipt.state())) return new Result(checked(receipt.reference()), true);
        if (!"PENDING".equals(receipt.state()) || !MessageDigest.isEqual(claim, receipt.claim())) throw unavailable();
        String reference = checked(work.get());
        int updated = jdbc.update("UPDATE scoped_command_receipt SET state='COMPLETED', result_ref=?" + KEY
                        + " AND state='PENDING' AND claim_id=?", reference, tenant, actor, operation, key, claim);
        if (updated != 1) throw unavailable();
        return new Result(reference, false);
    }

    private record Receipt(byte[] digest, byte[] claim, String state, String reference) {}

    private static boolean identifier(String value) {
        return value != null && !value.isBlank() && !value.equals("*") && value.equals(value.strip())
                && value.codePointCount(0, value.length()) <= 64 && value.codePoints().noneMatch(Character::isISOControl);
    }

    private static String checked(String reference) {
        if (reference == null || reference.isBlank() || reference.length() > 128) throw unavailable();
        return reference;
    }

    private static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }

    private static byte[] parseKey(String key) {
        if (key != null && key.length() == 36) {
            try {
                UUID id = UUID.fromString(key);
                if (id.toString().equalsIgnoreCase(key) && id.variant() == 2
                        && id.version() == 7) return bytes(id);
            } catch (IllegalArgumentException ignored) {
                // Use the same error for malformed and unsupported UUIDs.
            }
        }
        throw new DcException(DcErrorCode.INVALID_REQUEST);
    }

    private static byte[] bytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    /** Length framing from the reviewed Commerce receipt candidate, including a distinct null value. */
    public static byte[] digest(String... fields) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            var length = ByteBuffer.allocate(Integer.BYTES);
            for (String field : fields) {
                digest.update(length.clear().putInt(field == null ? -1 : field.length()).array());
                if (field == null) continue;
                for (int i = 0; i < field.length(); i++) {
                    digest.update((byte) (field.charAt(i) >>> 8));
                    digest.update((byte) field.charAt(i));
                }
            }
            return digest.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
