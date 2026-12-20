package com.deepcommerce.configuration.application.release;

import com.deepcommerce.platform.release.ReleaseManifest;
import java.util.Optional;
import java.util.List;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;

/** Trusted local sources only. All locks are held until the Management transaction completes. */
public interface ReleaseAuthority {
    enum Application { COMMERCE, PAYMENT, INTEGRATION }
    enum Operation { PREPARE, ACTIVATE }
    record Publisher(Workspace workspace, String subject) {}
    record Ready(Workspace workspace, Application application, String releaseId) {}
    enum Delivery { READY, FAILED, REVOKED }

    /** The authenticated source is independent of the application named in the acknowledged payload. */
    record Acknowledgement(Ready target, Application authenticatedSource, ReleaseManifest.Components installed,
                           Delivery state, long issuedAtEpochSecond, long expiresAtEpochSecond) {}

    /** Lock the scoped draft first and resolve the publisher for this operation from a verified credential. */
    Optional<Publisher> lockPublisher(String credential, long draftId, Operation operation);

    /**
     * Lock and verify the current draft, independent approval and validation against the live baseline,
     * including the current Group constraints on rollback. Return the server-built manifest only.
     */
    Optional<ReleaseManifest> lockApproved(String credential, long draftId, String approval);

    /**
     * Lock the current local delivery and its authenticated application assignment until commit.
     * Resolve authenticatedSource from trusted transport identity, never the claimed target or selector.
     * Return all current matches so ambiguity cannot be collapsed. No remote calls or cached positives.
     * Revocation and delivery updates must take the same workspace head lock before the delivery lock.
     */
    List<Acknowledgement> lockReadiness(Ready expected);
}
