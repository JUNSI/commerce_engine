package com.deepcommerce.care;

import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.care.adapter.web.CareTicketController;
import com.deepcommerce.care.application.service.CareTicketService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import com.deepcommerce.care.domain.entity.CareTicket;
import com.deepcommerce.care.domain.entity.CareTicketComment;
import com.deepcommerce.care.domain.repository.CareTicketCommentRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@DirtiesContext
class UcareApplicationTests extends AbstractIntegrationTest {
    @Autowired CareTicketService service;
    @Autowired CareTicketController controller;
    @Autowired CareTicketCommentRepository comments;
    @Autowired CareMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void upgradesV3ButRejectsUntrackedCommentTableBeforeDdl() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("3").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.execute("CREATE TABLE care_ticket_comments (legacy_id INT PRIMARY KEY)");
            jdbc.update("INSERT INTO care_ticket_comments VALUES (27)");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            assertThat(assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade)))
                    .hasMessageContaining("care_ticket_comments");
            assertThat(jdbc.queryForObject("SELECT legacy_id FROM care_ticket_comments", Integer.class)).isEqualTo(27);
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'care_tickets'")).isEmpty();
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);

            jdbc.execute("RENAME TABLE care_ticket_comments TO archived_comments");
            jdbc.update("INSERT INTO cares (id, status) VALUES (5, 'INACTIVE')");
            guard.migrate(upgrade);
            guard.migrate(upgrade);
            assertThat(upgrade.info().pending()).isEmpty();
            assertThat(jdbc.queryForObject("SELECT status FROM cares WHERE id=5", String.class)).isEqualTo("INACTIVE");
            assertThat(jdbc.queryForObject("SELECT legacy_id FROM archived_comments", Integer.class)).isEqualTo(27);

            jdbc.update("UPDATE flyway_schema_history SET success=0 WHERE version='4'");
            assertThat(assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade)))
                    .hasMessageContaining("Unknown Care V4");
            assertThat(jdbc.queryForObject("SELECT success FROM flyway_schema_history WHERE version='4'",
                    Boolean.class)).isFalse();
        }
    }

    @Test
    void preservesTicketAndCommentsAcrossRejectedTransition() {
        var ticket = new CareTicket();
        ticket.setOrderNo("ORDER-1");
        var saved = service.create(ticket);
        var comment = new CareTicketComment();
        comment.setTicketId(saved.getId());
        comment.setAuthor("test");
        comment.setContent("售后记录");
        comments.saveAndFlush(comment);

        var change = new CareTicket();
        change.setStatus("InProgress");
        change.setSyncState("DIFF");
        change.setSyncDiffs("[1]");
        change.setAssignedTo("agent");
        change.setDescription("Investigating");
        change.setPriority("high");
        service.update(saved.getId(), change);
        change.setStatus("Closed");
        change.setDescription("must not persist");
        assertThat(assertThrows(DcException.class, () -> service.update(saved.getId(), change)).getErrorCode())
                .isEqualTo(DcErrorCode.INVALID_STATE_TRANSITION);
        var current = service.findById(saved.getId());
        assertThat(current.getTicketNo()).isEqualTo(saved.getTicketNo()).startsWith("TKT");
        assertThat(current.getStatus()).isEqualTo("InProgress");
        assertThat(current.getSyncState()).isEqualTo("DIFF");
        assertThat(current.getSyncDiffs()).isEqualTo("[1]");
        assertThat(current.getDescription()).isEqualTo("Investigating");
        assertThat(comments.findByTicketIdOrderByCreatedAtDesc(saved.getId()))
                .extracting(CareTicketComment::getContent).containsExactly("售后记录");
    }

    @Test
    void cancellationOnlyAffectsTheRequestedOrderAndType() {
        var lines = List.of("L1");
        var exchange = new CareTicket();
        exchange.setOrderNo("ORDER-2");
        exchange.setType("EXCHANGE");
        var exchangeId = service.create(exchange).getId();
        var returned = new CareTicket();
        returned.setOrderNo("ORDER-3");
        returned.setType("RETURN");
        var returnId = service.create(returned).getId();
        assertThat(service.checkExchangeEligibility("ORDER-2", lines)).isFalse();
        assertThat(assertThrows(DcException.class, () -> service.rollbackReturn("ORDER-2", lines, "test"))
                .getErrorCode()).isEqualTo(DcErrorCode.NOT_FOUND);
        service.rollbackExchange("ORDER-2", lines, "test");
        assertThat(service.findById(exchangeId).getStatus()).isEqualTo("Cancelled");
        assertThat(service.checkExchangeEligibility("ORDER-2", lines)).isTrue();
        assertThat(service.findById(returnId).getStatus()).isEqualTo("Open");
        service.rollbackReturn("ORDER-3", lines, "test");
        assertThat(service.findById(returnId).getStatus()).isEqualTo("Cancelled");
    }

    @Test
    void returnsTheSameTicketThroughDetailStatusAndNewestPage() {
        var ticket = new CareTicket();
        ticket.setOrderNo("ORDER-4");
        var created = controller.create(ticket);
        assertThat(created.getTraceId()).isNotBlank();
        var id = created.getData().getId();
        assertThat(controller.get(id).getData().getOrderNo()).isEqualTo("ORDER-4");
        var change = new CareTicket();
        change.setStatus("InProgress");
        controller.update(id, change);
        change.setStatus("Escalated");
        assertThat(controller.update(id, change).getData().getStatus()).isEqualTo("Escalated");
        assertThat(controller.byStatus("Escalated").getData()).extracting(CareTicket::getId).contains(id);
        assertThat(controller.byStatus("Open").getData()).extracting(CareTicket::getId).doesNotContain(id);
        var page = controller.list(PageRequest.of(0, 1, Sort.by("id").descending())).getData();
        assertThat(page.getSize()).isOne();
        assertThat(page.getData()).extracting(CareTicket::getId).containsExactly(id);
        assertThat(assertThrows(DcException.class, () -> controller.get(-1L)).getErrorCode())
                .isEqualTo(DcErrorCode.NOT_FOUND);
    }
}
