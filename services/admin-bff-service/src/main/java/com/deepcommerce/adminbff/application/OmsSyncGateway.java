package com.deepcommerce.adminbff.application;

import com.deepcommerce.platform.ownership.TransactionScope;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Management's authenticated Integration boundary. Scope predicates (including channels) must apply
 * before lookup, paging and counting. An unbound legacy row is never a match. The command owner
 * must atomically recheck the exact binding and revision before enqueueing, including on retry.
 */
public interface OmsSyncGateway {
    enum Action { HANDOFF, CANCEL, ENQUEUE, RETRY }
    enum Type { ORDER_PUSH, ORDER_CANCEL }
    enum State { PENDING, SYNCING, SUCCESS, FAILED, RETRYING, CANCELLED }
    record Access(String subject, TransactionScope scope, Set<String> channels, String vendor) {
        public Access { channels = Set.copyOf(channels); }
    }
    record Order(TransactionScope scope, String vendor, String channel, long orderId, String orderNo,
                 long revision, String status) {}
    record Sync(long id, Order order, Type type, State status, int retryCount, long revision) {}
    record Discrepancy(Order order, Sync sync) {}
    record Page(Access access, List<Sync> rows, long total) {
        public Page { rows = List.copyOf(rows); }
    }
    record Summary(Access access, long pending, long syncing, long failed, long success, long retrying) {}
    record Command(Access access, Action action, Order order, Sync previous) {}
    record Receipt(Command command, Sync record) {}

    Optional<Order> order(Access access, String orderNo);
    Optional<Sync> record(Access access, long id);
    Page records(Access access, int page, int size);
    Summary summary(Access access);
    List<Discrepancy> reconcile(Access access, int page, int size);
    Receipt submit(Command command);
}
