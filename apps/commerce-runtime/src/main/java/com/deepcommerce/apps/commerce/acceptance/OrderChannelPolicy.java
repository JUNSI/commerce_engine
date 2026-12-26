package com.deepcommerce.apps.commerce.acceptance;

import java.util.Locale;
import java.util.Set;

/**
 * Channel ownership policy aligned with the target architecture:
 * DTC touchpoints (website, mini-program, CRC, retail, pop-up/family) are
 * owned by Commerce Engine; marketplace channels (Tmall, New marketplace, ...)
 * keep their own order system and are synced read-only for display.
 */
public final class OrderChannelPolicy {

    private static final Set<String> MARKETPLACE_CHANNELS = Set.of(
        "tmall", "taobao", "marketplace", "marketplace2", "jd", "douyin", "pdd");

    private OrderChannelPolicy() {
    }

    public static boolean isMarketplace(String channel) {
        return isMarketplace(channel, null);
    }

    public static boolean isMarketplaceChannel(String channel) {
        String normalizedChannel = channel == null ? "" : channel.trim().toLowerCase(Locale.ROOT);
        return MARKETPLACE_CHANNELS.contains(normalizedChannel);
    }

    public static boolean isMarketplace(String channel, String sourceSystem) {
        String normalizedChannel = channel == null ? "" : channel.trim().toLowerCase(Locale.ROOT);
        if (MARKETPLACE_CHANNELS.contains(normalizedChannel)) {
            return true;
        }
        String source = sourceSystem == null ? "" : sourceSystem.trim().toUpperCase(Locale.ROOT);
        return source.startsWith("TMALL")
            || source.startsWith("MARKETPLACE")
            || source.contains("MARKETPLACE_SYNC")
            || source.startsWith("EXTERNAL_MARKET");
    }

    public static String channelGroup(String channel, String sourceSystem) {
        return isMarketplace(channel, sourceSystem) ? "MARKETPLACE" : "DTC";
    }
}
