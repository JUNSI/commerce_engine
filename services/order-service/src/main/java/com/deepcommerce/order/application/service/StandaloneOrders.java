package com.deepcommerce.order.application.service;

import com.deepcommerce.order.application.service.StandaloneOrderAuthority.Buyer;
import com.deepcommerce.order.application.service.StandaloneOrderAuthority.Operation;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class StandaloneOrders {
    private final Optional<StandaloneOrderAuthority> authority;
    private final OrderService orders;
    private final OrderRepository repository;
    private final JdbcTemplate jdbc;

    @Transactional
    public Order create(String authorization, String tenant, String channel, String key, Map<String, Object> intent) {
        Buyer buyer = verified(authorization, tenant, Operation.CREATE);
        if (key.isBlank() || channel.isBlank()) throw new DcException(DcErrorCode.INVALID_REQUEST);
        var draft = authority.orElseThrow().authorizeDraft(buyer, channel, intent);
        if (draft == null) throw new DcException(DcErrorCode.FORBIDDEN);
        String scopedKey = hex("standalone.create.v1", tenant, buyer.issuer(), buyer.subject(), key);
        String hash = hex(buyer.maison(), buyer.market(), buyer.sellingEntity(), Long.toString(buyer.customerId()),
                channel, draft.amount().toPlainString(), draft.currency(), draft.fingerprint());
        Order result = orders.createOrder(buyer.customerId(), draft.amount(), draft.currency(), draft.items(),
                channel, scopedKey, hash, saved -> jdbc.update("""
                        INSERT INTO order_ownership
                            (order_id, order_no, tenant_id, maison_id, market_id, selling_entity_id, principal_key,
                             creation_release_id, creation_trace_id)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, saved.getId(), saved.getOrderNo(), tenant, buyer.maison(), buyer.market(),
                        buyer.sellingEntity(), principal(buyer), draft.releaseId(),
                        com.deepcommerce.platform.trace.TraceContext.getOrCreate()));
        // Replays must already have a matching owner. Never adopt a legacy order.
        return owned(buyer, result.getOrderNo(), result);
    }

    @Transactional(readOnly = true)
    public Order read(String authorization, String tenant, String number) {
        Buyer buyer = verified(authorization, tenant, Operation.READ);
        return owned(buyer, number, repository.findByOrderNo(number)
                .orElseThrow(() -> new DcException(DcErrorCode.ORDER_NOT_FOUND)));
    }

    private Buyer verified(String authorization, String tenant, Operation operation) {
        if (authorization == null || authorization.isBlank()) throw new DcException(DcErrorCode.UNAUTHORIZED);
        var provider = authority.orElseThrow(() -> new DcException(DcErrorCode.FORBIDDEN));
        Buyer buyer = provider.verify(authorization, tenant, operation);
        if (buyer == null || !buyer.tenant().equals(tenant)) throw new DcException(DcErrorCode.FORBIDDEN);
        return buyer;
    }

    private Order owned(Buyer buyer, String number, Order order) {
        // Compare in Java to avoid case folding and trailing-space equivalence in legacy SQL collations.
        if (!number.equals(order.getOrderNo()) || !Long.valueOf(buyer.customerId()).equals(order.getCustomerId())
                || !jdbc.query("""
                    SELECT order_no, tenant_id, maison_id, market_id, selling_entity_id, principal_key
                    FROM order_ownership WHERE order_id = ?
                    """, (rs, row) -> number.equals(rs.getString(1)) && buyer.tenant().equals(rs.getString(2))
                        && buyer.maison().equals(rs.getString(3)) && buyer.market().equals(rs.getString(4))
                        && buyer.sellingEntity().equals(rs.getString(5))
                        && MessageDigest.isEqual(principal(buyer), rs.getBytes(6)), order.getId())
                        .equals(java.util.List.of(true))) {
            throw new DcException(DcErrorCode.ORDER_NOT_FOUND);
        }
        return order;
    }

    private static byte[] principal(Buyer buyer) {
        return digest("commerce.ownership.v1", "CUSTOMER", buyer.issuer(), buyer.subject());
    }

    private static String hex(String... values) {
        return HexFormat.of().formatHex(digest(values));
    }

    // Same length-framed UTF-16 encoding as Commerce PrincipalKey.
    private static byte[] digest(String... values) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                for (int shift = 24; shift >= 0; shift -= 8) digest.update((byte) (value.length() >>> shift));
                for (int i = 0; i < value.length(); i++) {
                    digest.update((byte) (value.charAt(i) >>> 8));
                    digest.update((byte) value.charAt(i));
                }
            }
            return digest.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
