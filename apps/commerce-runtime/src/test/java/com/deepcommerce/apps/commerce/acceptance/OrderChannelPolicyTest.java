package com.deepcommerce.apps.commerce.acceptance;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderChannelPolicyTest {

    @Test
    void dtcTouchpointsAreOwnedByCommerceEngine() {
        for (String channel : new String[]{"web", "mini_program", "crc", "retail", "popup", "family"}) {
            assertThat(OrderChannelPolicy.isMarketplace(channel)).isFalse();
            assertThat(OrderChannelPolicy.channelGroup(channel, "COMMERCE_RUNTIME")).isEqualTo("DTC");
        }
    }

    @Test
    void marketplaceChannelsAreExternalSyncedReadOnly() {
        assertThat(OrderChannelPolicy.isMarketplace("tmall")).isTrue();
        assertThat(OrderChannelPolicy.isMarketplace("TMALL", "TMALL_BQHUB")).isTrue();
        assertThat(OrderChannelPolicy.isMarketplace("web", "MARKETPLACE_SYNC")).isTrue();
        assertThat(OrderChannelPolicy.isMarketplace("marketplace")).isTrue();
        assertThat(OrderChannelPolicy.channelGroup("tmall", null)).isEqualTo("MARKETPLACE");
    }
}
