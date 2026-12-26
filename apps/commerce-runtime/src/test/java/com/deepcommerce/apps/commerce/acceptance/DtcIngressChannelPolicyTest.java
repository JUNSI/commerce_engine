package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DtcIngressChannelPolicyTest {

    @Test
    void baseChannelsAllowedAndNormalized() {
        assertEquals("web", DtcIngressController.normalizeChannel("WEB", false));
        assertEquals("crc", DtcIngressController.normalizeChannel(" crc ", false));
        assertEquals("retail", DtcIngressController.normalizeChannel("Retail", false));
    }

    @Test
    void extendedChannelsRequireFlag() {
        DcException error = assertThrows(DcException.class,
            () -> DtcIngressController.normalizeChannel("mini-program", false));
        assertEquals(DcErrorCode.FORBIDDEN, error.getErrorCode());
        assertTrue(error.getMessage().contains("extended"));
        assertEquals("mini_program", DtcIngressController.normalizeChannel("mini-program", true));
        assertEquals("popup", DtcIngressController.normalizeChannel("popup", true));
        assertEquals("family", DtcIngressController.normalizeChannel("family", true));
    }

    @Test
    void marketplaceChannelsAreRejectedAsReadOnly() {
        for (String channel : new String[]{"tmall", "taobao", "marketplace2", "jd", "douyin", "pdd"}) {
            DcException error = assertThrows(DcException.class,
                () -> DtcIngressController.normalizeChannel(channel, true));
            assertEquals(DcErrorCode.FORBIDDEN, error.getErrorCode());
            assertTrue(error.getMessage().contains("read-only"));
        }
    }

    @Test
    void unknownChannelRejected() {
        DcException error = assertThrows(DcException.class,
            () -> DtcIngressController.normalizeChannel("carrier-pigeon", true));
        assertEquals(DcErrorCode.INVALID_REQUEST, error.getErrorCode());
    }
}
