package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.common.web.dto.OrderReadViews.SagaAvailability;
import com.deepcommerce.common.web.dto.OrderReadViews.SagaTrace;
import com.deepcommerce.common.web.dto.OrderReadViews.Workflow;
import com.deepcommerce.common.web.dto.OrderReadViews.WorkflowStep;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/** Runs after the owner has resolved the visible order in the same database transaction. */
@Component
@Profile("commerce-api")
class CommerceOrderSagaReads {
    private static final int MAX_WORKFLOWS = 20;
    private static final int MAX_STEPS = 200;
    private static final SagaTrace UNAVAILABLE = new SagaTrace(SagaAvailability.UNAVAILABLE, null);
    private final NamedParameterJdbcTemplate jdbc;

    CommerceOrderSagaReads(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    SagaTrace read(MapSqlParameterSource scope) {
        try {
            var instances = jdbc.query("""
                    SELECT s.id, s.saga_type, s.status, s.dry_run
                    FROM order_saga_link link JOIN saga_instances s ON s.id = link.saga_instance_id
                    WHERE link.order_id = :id AND link.tenant_id = :tenant AND link.maison_id = :maison
                      AND link.market_id = :market AND link.selling_legal_entity_id = :seller
                    ORDER BY s.id LIMIT :workflowLimit
                    """, scope.addValue("workflowLimit", MAX_WORKFLOWS + 1),
                    (row, index) -> new Instance(row.getLong("id"), row.getString("saga_type"), row.getString("status"),
                            row.getObject("dry_run", Boolean.class)));
            if (instances.isEmpty()) {
                return new SagaTrace(SagaAvailability.AVAILABLE, List.of());
            }
            if (instances.size() > MAX_WORKFLOWS) {
                return UNAVAILABLE;
            }
            var steps = jdbc.query("""
                    SELECT id, saga_instance_id, step_index, step_name, status, compensated, started_at, completed_at
                    FROM saga_steps WHERE saga_instance_id IN (:ids)
                    ORDER BY saga_instance_id, step_index, id LIMIT :stepLimit
                    """, new MapSqlParameterSource().addValue("ids", instances.stream().map(Instance::id).toList())
                            .addValue("stepLimit", MAX_STEPS + 1),
                    (row, index) -> new ScopedStep(row.getLong("saga_instance_id"), new WorkflowStep(row.getLong("id"),
                            row.getInt("step_index"), row.getString("step_name"), row.getString("status"),
                            row.getObject("compensated", Boolean.class), time(row, "started_at"), time(row, "completed_at"))));
            if (steps.size() > MAX_STEPS) {
                return UNAVAILABLE;
            }
            var byInstance = steps.stream().collect(Collectors.groupingBy(ScopedStep::instanceId,
                    Collectors.mapping(ScopedStep::step, Collectors.toList())));
            return new SagaTrace(SagaAvailability.AVAILABLE, instances.stream().map(instance -> new Workflow(
                    instance.id(), instance.type(), instance.status(), instance.dryRun(),
                    byInstance.getOrDefault(instance.id(), List.of()))).toList());
        } catch (DataAccessException unavailable) {
            return UNAVAILABLE;
        }
    }

    private static String time(ResultSet row, String column) throws SQLException {
        var value = row.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toString();
    }

    private record Instance(long id, String type, String status, Boolean dryRun) {}
    private record ScopedStep(long instanceId, WorkflowStep step) {}
}
