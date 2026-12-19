package com.deepcommerce.campaign;

import com.deepcommerce.campaign.application.service.CampaignService;
import com.deepcommerce.campaign.domain.entity.Campaign;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MySQLContainer;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@DirtiesContext
class UcampaignApplicationTests extends AbstractIntegrationTest {
    @Autowired CampaignService campaigns;
    @Autowired CampaignMigrationGuard guard;
    @Autowired Flyway flyway;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("6");
        guard.migrate(flyway);
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void refusesUnreconciledV5BeforeChangingHistoryOrTables() {
        try (var legacy = new MySQLContainer<>("mysql:8.0.29")) {
            legacy.start();
            var config = Flyway.configure().dataSource(legacy.getJdbcUrl(), legacy.getUsername(), legacy.getPassword());
            config.target("5").load().migrate();
            var upgrade = Flyway.configure().dataSource(config.getDataSource()).load();
            var jdbc = new JdbcTemplate(config.getDataSource());
            jdbc.update("INSERT INTO campaigns(id, status) VALUES (27, 'ACTIVE')");
            var history = jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
            var definition = jdbc.queryForMap("SHOW CREATE TABLE campaigns");

            var rejection = assertThrows(IllegalStateException.class, () -> guard.migrate(upgrade));
            assertThat(rejection).hasMessageContaining("reconciliation");
            assertThat(jdbc.queryForMap("SHOW CREATE TABLE campaigns")).isEqualTo(definition);
            assertThat(jdbc.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
            assertThat(jdbc.queryForObject("SELECT status FROM campaigns WHERE id=27", String.class)).isEqualTo("ACTIVE");
            assertThat(jdbc.queryForList("SHOW TABLES LIKE 'campaign_ownership'")).isEmpty();
        }
    }

    @Test
    void persistsCampaignAndEnforcesPublicationAndDiscountBoundaries() {
        var input = new Campaign();
        input.setName("Test campaign");
        input.setType("DISCOUNT");
        input.setChannel("WEB");
        input.setStartAt(LocalDateTime.now().minusDays(1));
        input.setEndAt(LocalDateTime.now().plusDays(1));
        input.setDiscountType("percentage");
        input.setDiscountValue(BigDecimal.TEN);
        input.setMaxDiscountAmount(new BigDecimal("12.50"));
        input.setApplicableSkus("SKU-A");
        var saved = campaigns.create(input);
        var id = saved.getId();
        assertThat(campaigns.findByCampaignNo(saved.getCampaignNo()).getId()).isEqualTo(id);
        assertThat(campaigns.findApplicableCampaigns("WEB", "B", "S", List.of("SKU-A"))).isEmpty();
        assertThat(campaigns.publish(id).getReviewStatus()).isEqualTo("PUBLISHED");
        assertThat(assertThrows(DcException.class, () -> campaigns.publish(id)).getErrorCode())
                .isEqualTo(DcErrorCode.INVALID_REQUEST);
        assertThat(campaigns.findApplicableCampaigns("WEB", "B", "S", List.of("SKU-A")))
                .extracting(Campaign::getId).containsExactly(id);
        assertThat(campaigns.findApplicableCampaigns("POS", "B", "S", List.of("SKU-A"))).isEmpty();
        assertThat(campaigns.calculateDiscount(id, new BigDecimal("100"))).isEqualByComparingTo("10.00");
        assertThat(campaigns.calculateDiscount(id, new BigDecimal("200"))).isEqualByComparingTo("12.50");

        var patch = new Campaign();
        patch.setChannel("WEB");
        patch.setReviewStatus("PUBLISHED");
        patch.setName("Updated");
        patch.setFeatured(true);
        campaigns.update(id, patch);
        assertThat(campaigns.findFeaturedCampaigns()).extracting(Campaign::getName).containsExactly("Updated");
        assertThat(campaigns.incrementUsage(id).getUsageCount()).isOne();
        assertThat(campaigns.incrementViewCount(id).getViewCount()).isOne();
        assertThat(campaigns.incrementEnrollCount(id).getEnrollCount()).isOne();
        assertThat(campaigns.list(PageRequest.of(0, 5)).getTotalElements()).isOne();
        campaigns.delete(id);
        assertThat(campaigns.findActiveCampaigns()).isEmpty();
        assertThat(campaigns.calculateDiscount(id, BigDecimal.TEN)).isEqualByComparingTo(BigDecimal.ZERO);
    }
}
