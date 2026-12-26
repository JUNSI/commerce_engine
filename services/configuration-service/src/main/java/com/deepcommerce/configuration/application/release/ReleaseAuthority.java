package com.deepcommerce.configuration.application.release;

import com.deepcommerce.platform.release.ReleaseManifest;
import java.util.List;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;

/** Trusted local sources only. All locks are held until the Management transaction completes. */
public interface ReleaseAuthority extends ReleaseAuthorization {
    enum Application { COMMERCE, PAYMENT, INTEGRATION }
    enum Operation { PREPARE, ACTIVATE }
    record Publisher(Workspace workspace, String subject) {}
    record Ready(Workspace workspace, Application application, String releaseId) {}
    enum Delivery { READY, FAILED, REVOKED }

    /** The authenticated source is independent of the application named in the acknowledged payload. */
    record Acknowledgement(Ready target, Application authenticatedSource, ReleaseManifest.Components installed,
                           Delivery state, long issuedAtEpochSecond, long expiresAtEpochSecond) {}

    /**
     * Lock the current local delivery and its authenticated application assignment until commit.
     * Resolve authenticatedSource from trusted transport identity, never the claimed target or selector.
     * Return all current matches so ambiguity cannot be collapsed. No remote calls or cached positives.
     * Revocation and delivery updates must take the same workspace head lock before the delivery lock.
     */
    List<Acknowledgement> lockReadiness(Ready expected);
}
