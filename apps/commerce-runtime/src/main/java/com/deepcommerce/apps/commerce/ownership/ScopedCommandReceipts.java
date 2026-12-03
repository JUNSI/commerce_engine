package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;
import java.util.function.LongSupplier;

/** Receipts for local Commerce writes that return an immutable resource ID. */
@Component
@Profile("commerce-api")
class ScopedCommandReceipts {
    enum Command { ORDER_EXPORT_SUBMIT }

    private static final String KEY_PREDICATE = """
            WHERE tenant_id=? AND actor_digest=? AND command_name=? AND request_key=?
            """;

    private final JdbcTemplate jdbc;

    ScopedCommandReceipts(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The work must participate in this transaction and contain only Commerce database writes. */
    @Transactional
    public long execute(Caller caller, TransactionScope scope, Command command, String key, byte[] request, LongSupplier work) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        var tenant = scope.tenantId().value();
        var actor = command == Command.ORDER_EXPORT_SUBMIT && caller.exportOperator() != null
                ? digest(caller.issuer(), caller.audience(), caller.kind().name(), caller.subject(), "export-operator-v1", caller.exportOperator())
                : digest(caller.issuer(), caller.audience(), caller.kind().name(), caller.subject());
        var operation = command.name();
        var requestKey = keyBytes(requestId(key));
        var claim = keyBytes(UUID.randomUUID());
        jdbc.update("""
                INSERT INTO scoped_command_receipt
                    (tenant_id, actor_digest, command_name, request_key, request_digest, claim_id)
                VALUES (?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE command_name=command_name
                """, tenant, actor, operation, requestKey, request, claim);
        var receipt = jdbc.queryForObject("""
                SELECT request_digest, claim_id, result_id FROM scoped_command_receipt
                """ + KEY_PREDICATE + "FOR UPDATE",
                (row, index) -> new Receipt(row.getBytes("request_digest"), row.getBytes("claim_id"),
                        row.getObject("result_id", Long.class)), tenant, actor, operation, requestKey);
        if (receipt == null) {
            throw unavailable();
        }
        if (!MessageDigest.isEqual(receipt.request(), request)) {
            throw new DcException(DcErrorCode.CONFLICT);
        }
        if (receipt.result() != null) {
            return receipt.result();
        }
        if (!MessageDigest.isEqual(receipt.claim(), claim)) {
            throw unavailable();
        }
        long result = work.getAsLong();
        if (result <= 0 || jdbc.update("UPDATE scoped_command_receipt SET result_id=? " + KEY_PREDICATE
                        + "AND claim_id=? AND result_id IS NULL",
                result, tenant, actor, operation, requestKey, claim) != 1) {
            throw unavailable();
        }
        return result;
    }

    private record Receipt(byte[] request, byte[] claim, Long result) {}

    static byte[] digest(String... parts) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            var length = ByteBuffer.allocate(Integer.BYTES);
            for (String part : parts) {
                digest.update(length.clear().putInt(part == null ? -1 : part.length()).array());
                if (part != null) {
                    for (int i = 0; i < part.length(); i++) {
                        char value = part.charAt(i);
                        digest.update((byte) (value >>> 8));
                        digest.update((byte) value);
                    }
                }
            }
            return digest.digest();
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
    }

    private static UUID requestId(String key) {
        if (key != null && key.length() == 36) {
            try {
                UUID id = UUID.fromString(key);
                if (id.version() == 7 && id.variant() == 2 && id.toString().equalsIgnoreCase(key)) {
                    return id;
                }
            } catch (IllegalArgumentException invalid) {
                // An unrecognized representation is a bad request.
            }
        }
        throw new DcException(DcErrorCode.INVALID_REQUEST);
    }

    private static byte[] keyBytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    private static DcException unavailable() {
        return new DcException(DcErrorCode.INTERNAL_ERROR, true);
    }
}
