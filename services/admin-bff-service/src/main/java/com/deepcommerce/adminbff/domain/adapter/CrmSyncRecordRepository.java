package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.repository.Repository;

/** Legacy rows have no trusted owner. Do not use them as a read model or as commands. */
public interface CrmSyncRecordRepository extends Repository<CrmSyncRecord, Long> {
    CrmSyncRecord save(CrmSyncRecord record);
}
