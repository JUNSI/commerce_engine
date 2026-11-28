package com.deepcommerce.campaign;

import com.deepcommerce.campaign.application.service.CampaignService;
import com.deepcommerce.campaign.domain.entity.Campaign;
import com.deepcommerce.campaign.domain.repository.CampaignRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CampaignServiceTest {

    @Mock
    private CampaignRepository repository;

    @InjectMocks
    private CampaignService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        Campaign campaign = new Campaign();
        campaign.setName("Test Campaign");
        var entity = service.create(campaign);
        assertThat(entity).isNotNull();
        assertThat(entity.getName()).isEqualTo("Test Campaign");
    }
}
