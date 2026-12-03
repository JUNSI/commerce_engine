package com.deepcommerce.apps.commerce.oms;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Typed OMS operation boundary for trusted Commerce workflows. */
@Service
public class CommerceOmsGateway {
    private static final Pattern CONNECTOR = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private final OrderOwnershipRepository orders;
    private final CommerceOmsTransport transport;

    public enum Status { SUCCEEDED, REJECTED, UNKNOWN, UNAVAILABLE, MISCONFIGURED }
    public enum Source { REAL, CACHE, FIXTURE, SIMULATED }

    public record Command(TransactionScope scope, long orderId, String connector, UUID workflowCommandId) {
        public Command {
            Objects.requireNonNull(scope, "Scope required");
            Objects.requireNonNull(workflowCommandId, "Durable workflow command ID required");
            if (orderId <= 0 || connector == null || !CONNECTOR.matcher(connector).matches()) {
                throw new IllegalArgumentException("Order ID and connector are required");
            }
        }
    }

    public record Result(String requestReference, String originalRequestReference, Status status, String externalOperationId,
                         Source source, Instant observedAt, String reasonCode) {}

    CommerceOmsGateway(OrderOwnershipRepository orders, CommerceOmsTransport transport) {
        this.orders = orders;
        this.transport = transport;
    }

    public Result handoff(Command command) {
        Order order = ownedOrder(command);
        return transport.handoff(command, handoffReference(command), order.getOrderNo());
    }

    public Result queryOriginal(Command command, UUID queryId, String knownExternalId) {
        Objects.requireNonNull(queryId, "Query ID required");
        ownedOrder(command);
        String original = handoffReference(command);
        return transport.queryOriginal(command, "ce-oms-query-" + digest(original, queryId.toString()), original, knownExternalId);
    }

    private Order ownedOrder(Command command) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("OMS transport cannot run inside a Commerce database transaction");
        }
        return orders.findOwnedOrder(command.orderId(), command.scope())
                .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND));
    }

    private static String handoffReference(Command command) {
        var scope = command.scope();
        return "ce-oms-handoff-" + digest(scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), Long.toString(command.orderId()), command.connector(),
                command.workflowCommandId().toString());
    }

    private static String digest(String... fields) {
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            var length = ByteBuffer.allocate(Integer.BYTES);
            for (String field : fields) {
                byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
                hash.update(length.clear().putInt(bytes.length).array());
                hash.update(bytes);
            }
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
    }
}
