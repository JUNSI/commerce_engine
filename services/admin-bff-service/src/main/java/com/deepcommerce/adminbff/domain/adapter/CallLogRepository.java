package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.repository.Repository;

/** Historical rows have no trusted scope. Keep the legacy writer only. */
public interface CallLogRepository extends Repository<CallLog, Long> {
    CallLog save(CallLog metric);
}
