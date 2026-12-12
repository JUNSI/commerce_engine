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
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Receipts for local Commerce writes and their immutable results. */
@Component
@Profile("commerce-api")
public class ScopedCommandReceipts {
    enum Command { ORDER_EXPORT_SUBMIT, ORDER_ACCEPT }

    public record OrderResult(long orderId, long version, String projectionEventId) {}

    private static final String KEY_PREDICATE = """
            WHERE tenant_id=? AND actor_digest=? AND command_name=? AND request_key=?
            """;

    private final JdbcTemplate jdbc;
    private final CommerceOwnershipOperations ownership;

    ScopedCommandReceipts(JdbcTemplate jdbc, CommerceOwnershipOperations ownership) {
        this.jdbc = jdbc;
        this.ownership = ownership;
    }

    /** The work must participate in this transaction and contain only Commerce database writes. */
    @Transactional
    public long execute(Caller caller, TransactionScope scope, Command command, String key, byte[] request, LongSupplier work) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        return run(caller, scope, command, key, request, false, () -> new Result(work.getAsLong(), null, null)).id();
    }

    /** The request digest is from the authorized typed checkout command. Order and Outbox writes join this transaction. */
    @Transactional
    public OrderResult executeOrderAcceptance(Caller caller, TransactionScope scope, String key,
            byte[] requestDigest, Supplier<OrderResult> work) {
        return executeOrderAcceptance(caller, scope, key, requestDigest, false, work);
    }

    /** Preserves original UUIDv4 request keys at the authenticated legacy bridge only. */
    @Transactional
    public OrderResult executeLegacyOrderAcceptance(Caller caller, TransactionScope scope, String key,
            byte[] requestDigest, Supplier<OrderResult> work) {
        if (caller == null || caller.checkoutDelegation() == null || !caller.checkoutDelegation().scope().equals(scope)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        return executeOrderAcceptance(caller, scope, key, requestDigest, true, work);
    }

    private OrderResult executeOrderAcceptance(Caller caller, TransactionScope scope, String key,
            byte[] requestDigest, boolean legacy, Supplier<OrderResult> work) {
        ownership.requireAssignment(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        if (requestDigest == null || requestDigest.length != 32) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        byte[] scopedRequest = digest("order-accept-v1", scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), HexFormat.of().formatHex(requestDigest));
        var result = run(caller, scope, Command.ORDER_ACCEPT, key, scopedRequest, legacy, () -> {
            var accepted = work.get();
            return new Result(accepted.orderId(), accepted.version(), accepted.projectionEventId());
        });
        return new OrderResult(result.id(), result.version(), result.eventId());
    }

    private Result run(Caller caller, TransactionScope scope, Command command, String key, byte[] request,
            boolean allowLegacyV4, Supplier<Result> work) {
        var tenant = scope.tenantId().value();
        var actor = command == Command.ORDER_EXPORT_SUBMIT && caller.exportOperator() != null
                ? digest(caller.issuer(), caller.audience(), caller.kind().name(), caller.subject(), "export-operator-v1", caller.exportOperator())
                : digest(caller.issuer(), caller.audience(), caller.kind().name(), caller.subject());
        var operation = command.name();
        var requestKey = keyBytes(requestId(key, allowLegacyV4));
        var claim = keyBytes(UUID.randomUUID());
        jdbc.update("""
                INSERT INTO scoped_command_receipt
                    (tenant_id, actor_digest, command_name, request_key, request_digest, claim_id)
                VALUES (?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE command_name=command_name
                """, tenant, actor, operation, requestKey, request, claim);
        var receipt = jdbc.queryForObject("""
                SELECT request_digest, claim_id, result_id, order_version, projection_event_id FROM scoped_command_receipt
                """ + KEY_PREDICATE + "FOR UPDATE",
                (row, index) -> new Receipt(row.getBytes("request_digest"), row.getBytes("claim_id"),
                        new Result(row.getObject("result_id", Long.class), row.getObject("order_version", Long.class),
                                row.getString("projection_event_id"))), tenant, actor, operation, requestKey);
        if (receipt == null) {
            throw unavailable();
        }
        if (!MessageDigest.isEqual(receipt.request(), request)) {
            throw new DcException(DcErrorCode.CONFLICT);
        }
        if (receipt.result().id() != null) {
            validateResult(command, receipt.result());
            return receipt.result();
        }
        if (!MessageDigest.isEqual(receipt.claim(), claim)) {
            throw unavailable();
        }
        Result result = work.get();
        validateResult(command, result);
        if (jdbc.update("UPDATE scoped_command_receipt SET result_id=?, order_version=?, projection_event_id=? " + KEY_PREDICATE
                        + "AND claim_id=? AND result_id IS NULL",
                result.id(), result.version(), result.eventId(), tenant, actor, operation, requestKey, claim) != 1) {
            throw unavailable();
        }
        return result;
    }

    private record Result(Long id, Long version, String eventId) {}
    private record Receipt(byte[] request, byte[] claim, Result result) {}

    private static void validateResult(Command command, Result result) {
        if (result.id() == null || result.id() <= 0) {
            throw unavailable();
        }
        if (command == Command.ORDER_ACCEPT && (result.version() == null || result.version() < 0
                || result.eventId() == null || result.eventId().isBlank() || result.eventId().length() > 64)) {
            throw unavailable();
        }
    }

    public static byte[] digest(String... parts) {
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

    static UUID requestId(String key) {
        return requestId(key, false);
    }

    private static UUID requestId(String key, boolean allowLegacyV4) {
        if (key != null && key.length() == 36) {
            try {
                UUID id = UUID.fromString(key);
                if ((id.version() == 7 || (allowLegacyV4 && id.version() == 4))
                        && id.variant() == 2 && id.toString().equalsIgnoreCase(key)) {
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
