package com.deepcommerce.apps.payment.psp;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * R1.2 PSP live gate for payment entry points.
 *
 * <p>{@code ce.spokes.psp.mode} defaults to {@code simulated}: the existing controlled
 * simulator path and its {@code simulated=true} markers stay untouched. In {@code live}
 * mode the gate fails closed:</p>
 * <ul>
 *   <li>endpoint or credential reference unset → DEPENDENCY_UNAVAILABLE;</li>
 *   <li>fully configured → still DEPENDENCY_UNAVAILABLE until a real PSP transport is
 *       wired, because falling back to the mock channels would fake a live payment.</li>
 * </ul>
 */
@Component
public class PspLiveGate {

    @Value("${ce.spokes.psp.mode:simulated}")
    private String mode;

    @Value("${ce.spokes.psp.endpoint:}")
    private String endpoint;

    @Value("${ce.spokes.psp.credential-ref:}")
    private String credentialRef;

    @Value("${ce.spokes.psp.transport-wired:false}")
    private boolean transportWired;

    public void requireUsable(String operation) {
        if (mode == null || mode.isBlank() || !"live".equalsIgnoreCase(mode.trim())) {
            return;
        }
        if (isBlank(endpoint) || isBlank(credentialRef)) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "PSP live mode is not configured: ce.spokes.psp.endpoint and ce.spokes.psp.credential-ref "
                    + "are required before " + operation + " (fail-closed)");
        }
        if (!transportWired) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "PSP live provider transport is not wired yet; refusing " + operation
                    + " instead of falling back to the simulator (fail-closed)");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
