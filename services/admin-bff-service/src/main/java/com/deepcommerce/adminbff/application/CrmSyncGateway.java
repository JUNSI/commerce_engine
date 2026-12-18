package com.deepcommerce.adminbff.application;

import com.deepcommerce.platform.ownership.TransactionScope;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Integration owns the original command and its delivery. Authorize the subject for the requested
 * operation and exact scope before lookup, ordering, counting or paging. Never infer ownership
 * from the vendor or a legacy payload. Enqueue must atomically recheck authorization, binding,
 * FAILED state and revision and deduplicate by original command and revision.
 */
public interface CrmSyncGateway {
    enum Operation { LIST, PRODUCT_HISTORY, SUMMARY, RETRY, CONTACT, ADD_TAGS, REMOVE_TAGS, READ_TAGS, CAMPAIGN, EVENT, PRODUCT }
    enum Type { CONTACT_SYNC, TAG_SYNC, EVENT_SYNC, CAMPAIGN_SEND, PRODUCT_SYNC }
    enum State { PENDING, SYNCING, SUCCESS, FAILED, RETRYING, CANCELLED }

    record Access(String subject, TransactionScope scope, Set<String> channels, String vendor, Operation operation) {
        public Access { channels = Set.copyOf(channels); }
    }
    record Binding(long id, TransactionScope scope, String channel, String vendor, Type type,
                   String commandId, String customerId, String sku) {}
    record Sync(Binding binding, State state, int retryCount, long revision,
                LocalDateTime createdAt, LocalDateTime updatedAt) {}
    record Query(Access access, int page, int size) {}
    record ProductHistory(Access access, String sku, List<Sync> rows) {
        public ProductHistory { rows = List.copyOf(rows); }
    }
    record Page(Query query, List<Sync> rows, long total) {
        public Page { rows = List.copyOf(rows); }
    }
    record Summary(Access access, long pending, long syncing, long failed, long success, long retrying, long cancelled) {}
    record Retry(Access access, Sync previous) {}
    record Receipt(Retry request, Sync accepted) {}

    record Intent(Access access, String customerId, String sku, String campaignId, String eventType,
                  List<String> tags, List<String> recipients) {
        public Intent {
            tags = List.copyOf(tags);
            recipients = List.copyOf(recipients);
        }
    }
    record Plan(Intent intent, String channel, String commandId, long revision) {}
    record Submission(Plan plan, Sync accepted) {}
    record Tags(Plan plan, List<String> values) {
        public Tags { values = List.copyOf(values); }
    }

    /** Resolve exactly one authorized source snapshot, including consent for every recipient. */
    Optional<Plan> resolve(Intent intent);
    /** Recheck the plan atomically and deduplicate by owner-issued command ID and revision. */
    Submission submit(Plan plan);
    /** Recheck read authorization and snapshot before reading any tags. */
    Tags readTags(Plan plan);

    Page records(Query query);
    ProductHistory productHistory(Access access, String sku);
    Summary summary(Access access);
    Optional<Sync> findForRetry(Access access, long id);
    Receipt enqueue(Retry request);
}
