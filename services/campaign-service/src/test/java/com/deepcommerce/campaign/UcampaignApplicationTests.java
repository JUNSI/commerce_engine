package com.deepcommerce.campaign;

import com.deepcommerce.campaign.domain.repository.CampaignRepository;
import com.deepcommerce.platform.consumer.ConsumedEventRepository;
import com.deepcommerce.platform.dlq.DeadLetterRepository;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class UcampaignApplicationTests {
    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoads() {
        org.assertj.core.api.Assertions.assertThat(context.getBeansOfType(
                com.deepcommerce.platform.outbox.OutboxRelayPoller.class)).isEmpty();
        org.assertj.core.api.Assertions.assertThat(context.getBeansOfType(
                org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
        assertThat(context.getBean(CampaignRepository.class).count()).isZero();
        assertThat(context.getBean(OutboxEventRepository.class).count()).isZero();
        assertThat(context.getBean(ConsumedEventRepository.class).count()).isZero();
        assertThat(context.getBean(DeadLetterRepository.class).count()).isZero();
    }
}
