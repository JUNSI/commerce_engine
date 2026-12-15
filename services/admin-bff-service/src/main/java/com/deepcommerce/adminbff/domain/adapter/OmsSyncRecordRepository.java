package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface OmsSyncRecordRepository extends JpaRepository<OmsSyncRecord, Long> {
    // MySQL's default collation folds case. Authorization identifiers must match exactly.
    String VISIBLE = """
            from OmsSyncRecord r join OrderEntity o on o.orderNo = r.orderNo
            where cast(o.orderNo as binary) = cast(r.orderNo as binary)
              and cast(r.vendor as binary) = cast(:vendor as binary)
              and cast(o.channel as binary) in :channels
            """;

    @Query("select r " + VISIBLE + " order by r.createdAt desc, r.id desc")
    Page<OmsSyncRecord> visibleRecords(String vendor, List<byte[]> channels, Pageable pageable);

    interface StatusCount {
        String getStatus();
        long getTotal();
    }

    @Query("select r.status as status, count(r) as total " + VISIBLE + " group by r.status")
    List<StatusCount> visibleCounts(String vendor, List<byte[]> channels);

    List<OmsSyncRecord> findByVendorAndOrderNoInOrderByCreatedAtDescIdDesc(String vendor, List<String> numbers);

    List<OmsSyncRecord> findByVendorAndStatusOrderByCreatedAtDesc(String vendor, String status);

    List<OmsSyncRecord> findByVendor(String vendor);
}
