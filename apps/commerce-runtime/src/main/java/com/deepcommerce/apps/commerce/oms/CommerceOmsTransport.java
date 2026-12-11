package com.deepcommerce.apps.commerce.oms;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Transport layer for OMS communication.
 * Handles the wire protocol for OMS gateway requests.
 */
@Slf4j
@Component
public class CommerceOmsTransport {

    public String send(String endpoint, String payload) {
        log.debug("Sending to OMS endpoint={}", endpoint);
        return "{}";
    }
}
