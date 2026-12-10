package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.cart.domain.repository.CartItemRepository;
import com.deepcommerce.cart.domain.repository.CartRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Allocates master-cart quantities to a derived checkout cart before final pricing and order admission. */
@Service
@Profile("commerce-api")
public class CommerceCheckoutCarts {
    public record Selection(long itemId, int quantity, long expectedVersion) {}

    private final CommerceOwnershipOperations ownership;
    private final CartOwnershipRepository owners;
    private final CartRepository carts;
    private final CartItemRepository lines;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectProvider<CheckoutCustomerAssignment> customers;

    @PersistenceContext
    private EntityManager entities;

    CommerceCheckoutCarts(CommerceOwnershipOperations ownership, CartOwnershipRepository owners,
                          CartRepository carts, CartItemRepository lines, NamedParameterJdbcTemplate jdbc,
                          ObjectProvider<CheckoutCustomerAssignment> customers) {
        this.ownership = ownership;
        this.owners = owners;
        this.carts = carts;
        this.lines = lines;
        this.jdbc = jdbc;
        this.customers = customers;
    }

    @Transactional
    public long split(Caller caller, TransactionScope scope, long masterId, List<Selection> request) {
        var selections = validate(request);
        var buyer = buyer(caller, scope);
        var owner = scope(scope, masterId);
        Cart master = lockMaster(masterId, scope, buyer, owner);
        if (!"InPreparation".equals(master.getCartStatus()) || "Checkout".equals(master.getType())
                || master.getMasterCartId() != null || master.getReservationExpiryDate() != null) {
            throw conflict();
        }

        var original = lines.lockCartItems(masterId);
        var allocated = allocatedQuantities(owner, selections);
        var derived = prepareLines(original, selections, allocated, master.getCurrency());
        var checkout = checkoutCart(master);
        for (var line : derived) {
            line.checkout().setCart(checkout);
            checkout.getItems().add(line.checkout());
        }
        Cart saved = carts.save(checkout);
        owners.save(new CartOwnership(saved.getId(), saved.getCartNo(), scope, buyer.guestKey()));
        carts.flush();

        for (var line : derived) {
            insertLineage(owner, saved.getId(), line);
            if (line.complete()) {
                line.master().setLineStatus("CheckedOut");
                if (line.previouslyAllocated() == 0) {
                    line.master().setCheckoutCartLineId(line.checkout().getLineId());
                }
            } else {
                entities.lock(line.master(), LockModeType.PESSIMISTIC_FORCE_INCREMENT);
            }
        }
        return saved.getId();
    }

    private Buyer buyer(Caller caller, TransactionScope scope) {
        if (caller == null || (caller.kind() != Kind.GUEST && caller.kind() != Kind.CUSTOMER)) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        ownership.requireAssignment(caller.tenant(), scope);
        if (caller.kind() == Kind.GUEST) {
            return new Buyer(CommerceOwnershipOperations.guestKey(caller, scope), null);
        }
        var source = customers.getIfUnique();
        if (source == null) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        String id = source.customerId(caller, scope).filter(value -> !value.isBlank()).orElseThrow(
                () -> new DcException(DcErrorCode.FORBIDDEN));
        return new Buyer(null, id);
    }

    private Cart lockMaster(long masterId, TransactionScope scope, Buyer buyer, MapSqlParameterSource owner) {
        // Authorize against the database state including pending changes from the joining transaction.
        entities.flush();
        owner.addValue("guestKey", buyer.guestKey()).addValue("buyer", buyer.customerId());
        var found = jdbc.queryForList("""
                SELECT c.id FROM carts c JOIN cart_ownership owned ON owned.cart_id = c.id
                WHERE owned.cart_id = :master AND owned.tenant_id = :tenant AND owned.maison_id = :maison
                  AND owned.market_id = :market AND owned.selling_legal_entity_id = :seller
                  AND ((owned.guest_owner_key = :guestKey AND c.guest = 1 AND c.customer_id IS NULL AND c.customer_external_id IS NULL)
                    OR (owned.guest_owner_key IS NULL AND COALESCE(c.guest, 0) = 0 AND
                        CAST(c.customer_id AS BINARY) = CAST(:buyer AS BINARY)))
                FOR UPDATE
                """, owner, Long.class);
        if (found.isEmpty()) {
            throw new DcException(DcErrorCode.NOT_FOUND);
        }
        Cart master = owners.findOwnedCart(masterId, scope).orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
        // A transaction joining this command may already hold an older managed Cart.
        entities.refresh(master, LockModeType.PESSIMISTIC_WRITE);
        return master;
    }

    private Map<Long, Long> allocatedQuantities(MapSqlParameterSource owner, Map<Long, Selection> requested) {
        var totals = new HashMap<Long, Long>();
        jdbc.query("""
                SELECT master_line_id, quantity FROM checkout_cart_lineage
                WHERE master_cart_id = :master AND master_line_id IN (:ids) FOR UPDATE
                """, owner.addValue("ids", requested.keySet()), row -> {
            totals.merge(row.getLong("master_line_id"), row.getLong("quantity"), Long::sum);
        });
        return totals;
    }

    private static List<DerivedLine> prepareLines(List<CartItem> source, Map<Long, Selection> requested,
                                                   Map<Long, Long> allocated, String currency) {
        var selected = source.stream().filter(line -> requested.containsKey(line.getId())).toList();
        if (selected.size() != requested.size()) {
            throw invalid();
        }
        var childIds = new HashMap<String, String>();
        for (var line : selected) {
            if (line.getLineId() == null || line.getLineId().isBlank()
                    || childIds.putIfAbsent(line.getLineId(), newId()) != null) {
                throw conflict();
            }
        }
        var attachedLines = validateAttachments(source, childIds);
        return selected.stream().map(line -> {
            var selection = requested.get(line.getId());
            long alreadyAllocated = allocated.getOrDefault(line.getId(), 0L);
            if (!"Open".equals(line.getLineStatus()) || line.getVersion() == null
                    || line.getVersion() != selection.expectedVersion() || line.getQty() == null
                    || line.getSkuId() == null || line.getSkuId().isBlank()
                    || selection.quantity() + alreadyAllocated > line.getQty()
                    || line.getStockHoldId() != null || line.getReservationExpiryDate() != null) {
                throw conflict();
            }
            boolean complete = selection.quantity() + alreadyAllocated == line.getQty();
            // Splitting attached services needs a confirmed allocation rule for the whole group.
            if (attachedLines.contains(line.getLineId()) && (alreadyAllocated != 0 || !complete)) {
                throw conflict();
            }
            requirePrice(line, currency);
            return new DerivedLine(line, copyLine(line, selection.quantity(), childIds), alreadyAllocated, complete);
        }).toList();
    }

    private static Set<String> validateAttachments(List<CartItem> source, Map<String, String> selected) {
        var attachedLines = new HashSet<String>();
        var sourceIds = new HashMap<String, CartItem>();
        for (var line : source) {
            if (line.getLineId() != null && sourceIds.putIfAbsent(line.getLineId(), line) != null) {
                throw conflict();
            }
        }
        for (var line : source) {
            String parent = line.getParentLineId();
            boolean currentSelected = selected.containsKey(line.getLineId());
            if (parent != null && (currentSelected || selected.containsKey(parent))) {
                var originalParent = sourceIds.get(parent);
                if (!currentSelected || !selected.containsKey(parent) || originalParent == null
                        || originalParent.getParentLineId() != null) {
                    throw conflict();
                }
                attachedLines.add(parent);
                attachedLines.add(line.getLineId());
            }
        }
        return attachedLines;
    }

    private static void requirePrice(CartItem line, String currency) {
        try {
            if (currency != null && !currency.isBlank() && currency.equals(line.getUnitPriceCurrency())
                    && line.getUnitPriceAmount() != null && new BigDecimal(line.getUnitPriceAmount()).signum() >= 0) {
                return;
            }
        } catch (NumberFormatException invalid) {
            // A malformed amount cannot become a zero-price line.
        }
        throw invalid();
    }

    private static Cart checkoutCart(Cart master) {
        var checkout = new Cart();
        checkout.setCartNo(newId());
        checkout.setType("Checkout");
        checkout.setMasterCartId(master.getCartNo());
        checkout.setCartStatus("InPreparation");
        checkout.setPaymentState("Pending");
        checkout.setChannel(master.getChannel());
        checkout.setSubChannel(master.getSubChannel());
        checkout.setStore(master.getStore());
        checkout.setBoutiqueCode(master.getBoutiqueCode());
        checkout.setCreatedBySalesRepId(master.getCreatedBySalesRepId());
        checkout.setCustomerId(master.getCustomerId());
        checkout.setCustomerExternalId(master.getCustomerExternalId());
        checkout.setGuest(master.getGuest());
        checkout.setCurrency(master.getCurrency());
        checkout.setOrderReason(master.getOrderReason());
        checkout.setShippingAddress(master.getShippingAddress());
        checkout.setBillingAddress(master.getBillingAddress());
        checkout.setInvoiceType(master.getInvoiceType());
        checkout.setConsents(master.getConsents());
        checkout.setComments(master.getComments());
        checkout.setShippingAddressSnapshot(master.getShippingAddressSnapshot());
        checkout.setBillingAddressSnapshot(master.getBillingAddressSnapshot());
        checkout.setEddPreference(master.getEddPreference());
        return checkout;
    }

    private static CartItem copyLine(CartItem master, int quantity, Map<String, String> childIds) {
        var checkout = new CartItem();
        checkout.setLineId(childIds.get(master.getLineId()));
        checkout.setSkuId(master.getSkuId());
        checkout.setQty(quantity);
        checkout.setTransactionType(master.getTransactionType());
        checkout.setLineStatus("Open");
        checkout.setMasterCartLineId(master.getLineId());
        checkout.setParentLineId(childIds.get(master.getParentLineId()));
        checkout.setNdsk(master.getNdsk());
        checkout.setNstk(master.getNstk());
        checkout.setUnitPriceAmount(master.getUnitPriceAmount());
        checkout.setUnitPriceCurrency(master.getUnitPriceCurrency());
        return checkout;
    }

    private void insertLineage(MapSqlParameterSource owner, long checkoutId, DerivedLine line) {
        jdbc.update("""
                INSERT INTO checkout_cart_lineage (checkout_line_id, checkout_cart_id, master_line_id, master_cart_id,
                    tenant_id, maison_id, market_id, selling_legal_entity_id, quantity)
                VALUES (:checkoutLine, :checkout, :masterLine, :master, :tenant, :maison, :market, :seller, :quantity)
                """, owner.addValue("checkoutLine", line.checkout().getId()).addValue("checkout", checkoutId)
                .addValue("masterLine", line.master().getId()).addValue("quantity", line.checkout().getQty()));
    }

    private static Map<Long, Selection> validate(List<Selection> request) {
        if (request == null || request.isEmpty() || request.size() > 200) {
            throw invalid();
        }
        var selections = new HashMap<Long, Selection>();
        for (var selection : request) {
            if (selection == null || selection.itemId() <= 0 || selection.quantity() <= 0 || selection.expectedVersion() < 0
                    || selections.putIfAbsent(selection.itemId(), selection) != null) {
                throw invalid();
            }
        }
        return selections;
    }

    private static MapSqlParameterSource scope(TransactionScope scope, long masterId) {
        return new MapSqlParameterSource("master", masterId).addValue("tenant", scope.tenantId().value())
                .addValue("maison", scope.maisonId().value()).addValue("market", scope.marketId().value())
                .addValue("seller", scope.sellingLegalEntityId().value());
    }

    private static String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static DcException invalid() { return new DcException(DcErrorCode.INVALID_REQUEST); }

    private static DcException conflict() { return new DcException(DcErrorCode.CONFLICT); }

    private record Buyer(byte[] guestKey, String customerId) {}

    private record DerivedLine(CartItem master, CartItem checkout, long previouslyAllocated, boolean complete) {}
}
