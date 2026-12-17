package com.deepcommerce.configuration.application.release;

import com.deepcommerce.platform.release.ReleaseManifest;
import com.deepcommerce.platform.release.ReleaseManifest.Components;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReleaseManifestTest {
    private static final Components PARTS = new Components("d".repeat(64), "e".repeat(64),
            "f".repeat(64), "0".repeat(64));

    private static ReleaseManifest manifest(String maison, String baseline, Components parts) {
        return new ReleaseManifest(new Workspace("T1", maison), baseline, 42, 3, "APR1",
                "a".repeat(64), "b".repeat(64), "c".repeat(64), parts, null);
    }

    @Test void canonicalWireDigestSurvivesRoundTripAndBindsTheEntireRevision() {
        var first = manifest("M1", null, PARTS);
        assertEquals("e5756965a45414eaeccd0b421e2abaf07744962f35e1a2195d8fe403d8d1f0c4", first.releaseId());
        assertEquals(first, ReleaseManifest.decode(first.encode(), first.releaseId()));
        assertNotEquals(first.releaseId(), manifest("m1", null, PARTS).releaseId());
        assertNotEquals(first.releaseId(), manifest("M1", first.releaseId(), PARTS).releaseId());
        var changed = manifest("M1", null, new Components(PARTS.configuration(), PARTS.rules(),
                PARTS.workflow(), "1".repeat(64)));
        assertNotEquals(first.releaseId(), changed.releaseId());
        assertThrows(IllegalStateException.class, () -> ReleaseManifest.decode(changed.encode(), first.releaseId()));
    }

    @Test void malformedScopeOrMissingCompatibleComponentCannotProduceARelease() {
        assertThrows(IllegalArgumentException.class, () -> new Workspace("default", "M1"));
        assertThrows(IllegalArgumentException.class, () -> manifest("M*1", null, PARTS));
        assertThrows(IllegalArgumentException.class, () -> manifest("M1", "latest", PARTS));
        assertThrows(IllegalArgumentException.class, () -> new Components(PARTS.configuration(), PARTS.rules(),
                PARTS.workflow(), null));
        assertThrows(IllegalArgumentException.class, () -> new Components(PARTS.configuration(), PARTS.rules(),
                PARTS.workflow(), "F".repeat(64)));
    }
}
