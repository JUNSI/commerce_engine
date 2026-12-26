package com.deepcommerce.payment.application.service;

import com.deepcommerce.payment.application.service.PaymentOrderAccess.Action;
import com.deepcommerce.payment.application.service.PaymentOrderAccess.ChannelEvidence;
import com.deepcommerce.payment.application.service.PaymentOrderAccess.Order;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentStatus;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.platform.outbox.OutboxCreationFacts;
import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Legacy Payment commands. All references come from an admitted order or a previously bound payment. */
@Service
@RequiredArgsConstructor
public class PaymentOrderCommands {
    private final Optional<PaymentOrderAccess> access;
    private final Optional<ChannelEvidence> evidence;
    private final PaymentRepository payments;
    private final JdbcTemplate jdbc;
    private final OutboxWriter outbox;
    private final ObjectMapper json;

    public record Caller(String credential, String tenant, String channel) {
        @Override public String toString() { return "Caller[redacted]"; }
    }
    public record Intent(String orderNo, String method, BigDecimal amount, String currency) {}
    public record Receipt(String paymentNo, String orderNo, String status) {}
    private record Claim(byte[] request, String number, String status) {}

    public enum Failure { BAD_REQUEST, UNAUTHENTICATED, DENIED, NOT_FOUND, CONFLICT, UNAVAILABLE }
    public static final class Rejection extends RuntimeException {
        private final Failure failure;
        public Rejection(Failure failure) {
            super(failure.name());
            this.failure = failure;
        }
        public Failure failure() { return failure; }
    }

    @Transactional
    public Receipt create(Caller caller, String key, Action action, Intent intent, String trace) {
        if ((action != Action.CREATE && action != Action.PREAUTHORIZE) || intent == null
                || !text(intent.orderNo(), 255) || !text(intent.method(), 255)
                || !text(intent.currency(), 3) || intent.amount() == null) {
            throw new Rejection(Failure.BAD_REQUEST);
        }
        Order order = grant(caller, action, intent.orderNo());
        if (!order.orderNo().equals(intent.orderNo()) || !order.method().equals(intent.method())
                || !order.currency().equals(intent.currency()) || order.amount().compareTo(intent.amount()) != 0) {
            throw new Rejection(Failure.CONFLICT);
        }
        String command = commandKey(order, action, key);
        var previous = claim(order, action, command, intent.orderNo());
        if (previous != null) return previous;
        if (!order.expiresAt().isAfter(Instant.now())) throw new Rejection(Failure.CONFLICT);

        boolean preauth = action == Action.PREAUTHORIZE;
        String reference = preauth ? confirmation(order, action, command, null) : null;
        var payment = new Payment();
        payment.setPaymentNo(UUID.randomUUID().toString().replace("-", ""));
        payment.setOrderId(order.orderId());
        payment.setOrderNo(order.orderNo());
        payment.setAmount(order.amount());
        payment.setCurrency(order.currency());
        payment.setChannel(order.channel());
        payment.setPaymentMethod(order.method());
        payment.setIdempotencyKey(command);
        payment.setThirdPartyTxId(reference);
        payment.setStatus((preauth ? PaymentStatus.PREAUTHORIZED : PaymentStatus.CREATED).name());
        payments.saveAndFlush(payment);
        return record(order, payment, action, command, reference, trace);
    }

    @Transactional(readOnly = true)
    public Receipt read(Caller caller, String number) {
        Order order = grant(caller, Action.READ, number);
        return receipt(owned(order, number));
    }

    @Transactional
    public Receipt cancel(Caller caller, String number, String key, String trace) {
        Order order = grant(caller, Action.CANCEL, number);
        String command = commandKey(order, Action.CANCEL, key);
        var previous = claim(order, Action.CANCEL, command, number);
        if (previous != null) return previous;
        // Acquire the write lock before the first entity read, including for distinct retry keys.
        var ids = jdbc.queryForList("SELECT id FROM payments WHERE payment_no=? FOR UPDATE", Long.class, number);
        if (ids.size() != 1) throw new Rejection(Failure.NOT_FOUND);
        Payment payment = owned(order, number);
        if (!PaymentStatus.PREAUTHORIZED.name().equals(payment.getStatus())
                || !text(payment.getThirdPartyTxId(), 255)) throw new Rejection(Failure.CONFLICT);
        String reference = confirmation(order, Action.CANCEL, command, payment.getThirdPartyTxId());
        payment.setStatus(PaymentStatus.CLOSED.name());
        payments.saveAndFlush(payment);
        return record(order, payment, Action.CANCEL, command, reference, trace);
    }

    private Order grant(Caller caller, Action action, String target) {
        if (caller == null || !text(caller.credential(), 8192)) throw new Rejection(Failure.UNAUTHENTICATED);
        if (!ScopeIdentifier.isTenant(caller.tenant()) || !ScopeIdentifier.isExact(caller.channel())) throw new Rejection(Failure.DENIED);
        if (!text(target, 255)) throw new Rejection(Failure.BAD_REQUEST);
        Order o = access.orElseThrow(() -> new Rejection(Failure.UNAVAILABLE))
                .authorize(caller.credential(), caller.tenant(), caller.channel(), action, target);
        if (o == null || !caller.tenant().equals(o.tenant()) || !caller.channel().equals(o.channel())
                || !text(o.issuer(), 255) || !text(o.subject(), 255) || !ScopeIdentifier.isExact(o.maison())
                || !ScopeIdentifier.isExact(o.market()) || !ScopeIdentifier.isExact(o.sellingEntity())
                || o.orderId() <= 0 || !text(o.orderNo(), 255) || !text(o.quoteId(), 128)
                || !text(o.releaseId(), 128) || !text(o.merchantId(), 128) || !text(o.method(), 255)
                || !text(o.currency(), 3) || o.currency().length() != 3 || o.amount() == null
                || o.amount().signum() <= 0 || o.amount().stripTrailingZeros().scale() > 2
                || o.amount().precision() - o.amount().scale() > 16 || o.expiresAt() == null) {
            throw new Rejection(Failure.DENIED);
        }
        return o;
    }

    private Payment owned(Order o, String number) {
        Payment payment = payments.findByPaymentNo(number).orElseThrow(() -> new Rejection(Failure.NOT_FOUND));
        if (!number.equals(payment.getPaymentNo()) || !Long.valueOf(o.orderId()).equals(payment.getOrderId())
                || !o.orderNo().equals(payment.getOrderNo()) || !o.method().equals(payment.getPaymentMethod())
                || !o.currency().equals(payment.getCurrency()) || !o.channel().equals(payment.getChannel())
                || payment.getAmount() == null || o.amount().compareTo(payment.getAmount()) != 0
                || !Integer.valueOf(1).equals(jdbc.queryForObject("""
                        SELECT COUNT(*) FROM payment_order_commands
                        WHERE payment_no=? AND command_key=? AND origin_hash=? AND order_id=?
                          AND operation IN ('CREATE','PREAUTHORIZE') AND response_status IS NOT NULL
                        """, Integer.class, number, payment.getIdempotencyKey(), origin(o), o.orderId()))) {
            throw new Rejection(Failure.NOT_FOUND);
        }
        return payment;
    }

    private String confirmation(Order order, Action action, String key, String original) {
        var proof = evidence.orElseThrow(() -> new Rejection(Failure.UNAVAILABLE))
                .confirmed(action, order.orderNo(), key, original);
        if (proof == null || !text(proof.snapshotId(), 64)) throw new Rejection(Failure.UNAVAILABLE);
        if (!confirmationSnapshotId(order).equals(proof.snapshotId())
                || action != proof.action() || !key.equals(proof.commandKey())
                || !order.merchantId().equals(proof.merchantId()) || !order.orderNo().equals(proof.orderNo())
                || !order.currency().equals(proof.currency()) || proof.amount() == null
                || order.amount().compareTo(proof.amount()) != 0 || !text(proof.reference(), 255)
                || !Objects.equals(original, proof.originalAuthorization())) {
            throw new Rejection(Failure.CONFLICT);
        }
        return proof.reference();
    }

    private Receipt claim(Order order, Action action, String key, String target) {
        byte[] origin = origin(order);
        byte[] request = digest(action.name(), target, HexFormat.of().formatHex(origin));
        jdbc.update("""
                INSERT INTO payment_order_commands
                    (command_key,request_hash,origin_hash,operation,order_id,tenant_id,quote_id,release_id,merchant_id)
                VALUES (?,?,?,?,?,?,?,?,?)
                ON DUPLICATE KEY UPDATE command_key=command_key
                """, key, request, origin, action.name(), order.orderId(), order.tenant(),
                order.quoteId(), order.releaseId(), order.merchantId());
        Claim row = jdbc.queryForObject("""
                SELECT request_hash,payment_no,response_status FROM payment_order_commands
                WHERE command_key=? FOR UPDATE
                """, (rs, i) -> new Claim(rs.getBytes(1), rs.getString(2), rs.getString(3)), key);
        if (row == null || !MessageDigest.isEqual(row.request(), request)) throw new Rejection(Failure.CONFLICT);
        if (row.number() == null) return null;
        owned(order, row.number());
        return new Receipt(row.number(), order.orderNo(), row.status());
    }

    private Receipt record(Order order, Payment payment, Action action, String key, String channelRef, String trace) {
        Receipt result = receipt(payment);
        if (jdbc.update("""
                UPDATE payment_order_commands SET payment_no=?,response_status=?,channel_reference=?
                WHERE command_key=? AND payment_no IS NULL
                """, result.paymentNo(), result.status(), channelRef, key) != 1) {
            throw new Rejection(Failure.CONFLICT);
        }
        String type = switch (action) {
            case CREATE -> "payment.created.v1";
            case PREAUTHORIZE -> "payment.preauthorized.v1";
            case CANCEL -> "payment.preauth.cancelled.v1";
            default -> throw new IllegalStateException("Read operations do not publish events");
        };
        var facts = new OutboxCreationFacts(order.tenant(), "payment-service", payment.getVersion(), trace,
                order.releaseId(), null, order.channel(), null, result.paymentNo());
        try {
            String payload = json.writeValueAsString(Map.of("paymentNo", result.paymentNo(),
                    "orderNo", order.orderNo(), "amount", order.amount(), "currency", order.currency(), "traceId", trace));
            outbox.append(facts, "payment", result.paymentNo(), type, payload, "payment.events");
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize payment event", e);
        }
        return result;
    }

    private static Receipt receipt(Payment payment) {
        // The legacy HTTP envelope names the initial, unpaid state PENDING.
        String status = PaymentStatus.CREATED.name().equals(payment.getStatus()) ? "PENDING" : payment.getStatus();
        return new Receipt(payment.getPaymentNo(), payment.getOrderNo(), status);
    }

    private static String commandKey(Order o, Action action, String key) {
        if (!text(key, 255)) throw new Rejection(Failure.BAD_REQUEST);
        return HexFormat.of().formatHex(digest("payment.v1", o.issuer(), o.subject(), o.tenant(), action.name(), key));
    }

    /** Capture once with the trusted channel evidence. The command key and stored origin remain stable. */
    public static String confirmationSnapshotId(Order order) {
        return HexFormat.of().formatHex(digest("payment.confirmation.v1",
                HexFormat.of().formatHex(origin(order)), order.expiresAt().toString()));
    }

    private static byte[] origin(Order o) {
        return digest(o.issuer(), o.subject(), o.tenant(), o.maison(), o.market(), o.sellingEntity(),
                o.channel(), Long.toString(o.orderId()), o.orderNo(), o.quoteId(), o.releaseId(), o.merchantId(),
                o.method(), o.amount().stripTrailingZeros().toPlainString(), o.currency());
    }

    private static byte[] digest(String... fields) {
        try {
            var md = MessageDigest.getInstance("SHA-256");
            for (String value : fields) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                md.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
                md.update(bytes);
            }
            return md.digest();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static boolean text(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max && value.equals(value.strip())
                && value.codePoints().noneMatch(cp -> Character.isISOControl(cp)
                        || Character.getType(cp) == Character.SURROGATE);
    }
}
