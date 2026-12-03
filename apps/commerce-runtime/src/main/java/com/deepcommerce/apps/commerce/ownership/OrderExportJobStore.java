package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.importexport.domain.entity.ImportJob;
import com.deepcommerce.importexport.domain.repository.ImportJobRepository;
import com.deepcommerce.order.domain.ownership.OrderReportFilter;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@Repository
class OrderExportJobStore {
    private static final String JOB_COLUMNS = "SELECT job.id, job.job_no, job.status, job.total_records, ownership.artifact_token ";
    private static final String OWNED_JOBS = """
            FROM order_csv_export_scope ownership JOIN `import-exports` job ON job.id=ownership.job_id
            WHERE ownership.tenant_id=? AND ownership.maison_id=? AND ownership.market_id=?
              AND ownership.selling_legal_entity_id=?
            """;
    private static final RowMapper<Job> MAP_JOB = (row, index) -> {
        String token = row.getString("artifact_token");
        return new Job(row.getLong("id"), row.getString("job_no"), publicStatus(row.getString("status")), row.getObject("total_records", Integer.class),
                token == null ? null : UUID.fromString(token));
    };

    record Job(long id, String jobNumber, String status, Integer rowCount, UUID artifact) {}
    record Claim(long id, TransactionScope scope, OrderReportFilter filter, UUID token) {}

    private final ImportJobRepository jobs;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    OrderExportJobStore(ImportJobRepository jobs, JdbcTemplate jdbc, ObjectMapper json) {
        this.jobs = jobs;
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional
    public long submit(TransactionScope scope, OrderReportFilter filter) {
        var job = new ImportJob();
        job.setJobNo(UUID.randomUUID().toString().replace("-", ""));
        job.setJobName("Order CSV export");
        job.setJobType("EXPORT");
        job.setEntityType("orders");
        // Pre-projection workers recognize only PENDING/RUNNING and must never render custom columns.
        job.setStatus(OrderReportFilter.DEFAULT_COLUMNS.equals(filter.columns()) ? "PENDING" : "CSV_PENDING_V2");
        long id = jobs.saveAndFlush(job).getId();
        jdbc.update("""
                INSERT INTO order_csv_export_scope(job_id,tenant_id,maison_id,market_id,selling_legal_entity_id,filters)
                VALUES (?,?,?,?,?,?)
                """, id, scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), encode(filter));
        return id;
    }

    public Optional<Job> find(TransactionScope scope, long id) {
        return jdbc.query(JOB_COLUMNS + OWNED_JOBS + "AND ownership.job_id=?", MAP_JOB,
                scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), id).stream().findFirst();
    }

    public Optional<Job> findByNumber(TransactionScope scope, String jobNumber) {
        return jdbc.query(JOB_COLUMNS + OWNED_JOBS + "AND job.job_no=? AND CAST(job.job_no AS BINARY)=CAST(? AS BINARY)", MAP_JOB,
                scope.tenantId().value(), scope.maisonId().value(), scope.marketId().value(),
                scope.sellingLegalEntityId().value(), jobNumber, jobNumber).stream().findFirst();
    }

    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW, isolation = Isolation.REPEATABLE_READ)
    public Page<Job> list(TransactionScope scope, Pageable page) {
        String tenant = scope.tenantId().value();
        String maison = scope.maisonId().value();
        String market = scope.marketId().value();
        String seller = scope.sellingLegalEntityId().value();
        var createdAt = page.getSort().getOrderFor("createdAt");
        String orderBy = createdAt == null ? "ORDER BY ownership.job_id DESC" : createdAt.isAscending()
                ? "ORDER BY job.created_at ASC, ownership.job_id ASC"
                : "ORDER BY job.created_at DESC, ownership.job_id DESC";
        var rows = jdbc.query(JOB_COLUMNS + OWNED_JOBS + orderBy + " LIMIT ? OFFSET ?", MAP_JOB,
                tenant, maison, market, seller, page.getPageSize(), page.getOffset());
        long total = jdbc.queryForObject("SELECT COUNT(*) " + OWNED_JOBS, Long.class, tenant, maison, market, seller);
        return new PageImpl<>(rows, page, total);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<Claim> claim(Duration lease) {
        UUID token = UUID.randomUUID();
        var claim = jdbc.query("""
                SELECT ownership.* FROM order_csv_export_scope ownership
                JOIN `import-exports` job ON job.id=ownership.job_id
                WHERE ownership.artifact_token IS NULL AND job.status IN ('PENDING','RUNNING','CSV_PENDING_V2','CSV_RUNNING_V2')
                  AND (ownership.lease_until IS NULL OR ownership.lease_until <= UTC_TIMESTAMP(3))
                ORDER BY ownership.job_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (row, index) -> new Claim(row.getLong("job_id"),
                new TransactionScope(new TenantId(row.getString("tenant_id")), new MaisonId(row.getString("maison_id")),
                        new MarketId(row.getString("market_id")), new SellingLegalEntityId(row.getString("selling_legal_entity_id"))),
                decode(row.getString("filters")), token)).stream().findFirst();
        claim.ifPresent(next -> {
            jdbc.update("""
                    UPDATE order_csv_export_scope SET lease_token=?,lease_until=TIMESTAMPADD(MICROSECOND,?,UTC_TIMESTAMP(3))
                    WHERE job_id=?
                    """, token.toString(), Math.multiplyExact(lease.toMillis(), 1000), next.id());
            jdbc.update("""
                    UPDATE `import-exports` SET status=CASE WHEN status IN ('CSV_PENDING_V2','CSV_RUNNING_V2')
                        THEN 'CSV_RUNNING_V2' ELSE 'RUNNING' END, started_at=COALESCE(started_at,UTC_TIMESTAMP(6)),
                    updated_at=UTC_TIMESTAMP(6),version=version+1 WHERE id=?
                    """, next.id());
        });
        return claim;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean complete(Claim claim, int count) {
        String token = claim.token().toString();
        if (jdbc.update("""
                UPDATE order_csv_export_scope SET artifact_token=?,lease_token=NULL,lease_until=NULL
                WHERE job_id=? AND lease_token=? AND artifact_token IS NULL
                """, token, claim.id(), token) != 1) {
            return false;
        }
        if (jdbc.update("""
                UPDATE `import-exports` SET status='COMPLETED',file_name='orders.csv',total_records=?,success_records=?,
                completed_at=UTC_TIMESTAMP(6),updated_at=UTC_TIMESTAMP(6),version=version+1
                WHERE id=? AND status IN ('RUNNING','CSV_RUNNING_V2')
                """, count, count, claim.id()) != 1) {
            throw new IllegalStateException("Claimed export job is no longer running");
        }
        return true;
    }

    private String encode(OrderReportFilter filter) {
        try {
            ObjectNode stored = json.valueToTree(filter);
            if (OrderReportFilter.DEFAULT_COLUMNS.equals(filter.columns())) {
                stored.remove("columns");
            }
            return json.writeValueAsString(stored);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not store order export filters", failure);
        }
    }

    private static String publicStatus(String status) {
        return switch (status) {
            case "CSV_PENDING_V2" -> "PENDING";
            case "CSV_RUNNING_V2" -> "RUNNING";
            default -> status;
        };
    }

    private OrderReportFilter decode(String filter) {
        try {
            return json.readValue(filter, OrderReportFilter.class);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not read stored order export filters", failure);
        }
    }
}
