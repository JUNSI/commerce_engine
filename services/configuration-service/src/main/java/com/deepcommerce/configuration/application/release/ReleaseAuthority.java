package com.deepcommerce.configuration.application.release;

import com.deepcommerce.platform.release.ReleaseManifest;
import java.util.Optional;
import java.util.Set;
import com.deepcommerce.platform.release.ReleaseManifest.Workspace;

/** Trusted local sources only. All locks are held until the Management transaction completes. */
public interface ReleaseAuthority {
    enum Application { COMMERCE, PAYMENT, INTEGRATION }
    enum Operation { PREPARE, ACTIVATE }
    record Publisher(Workspace workspace, String subject) {}
    record Ready(Workspace workspace, Application application, String releaseId) {}

    /** Lock the scoped draft first and resolve the publisher for this operation from a verified credential. */
    Optional<Publisher> lockPublisher(String credential, long draftId, Operation operation);

    /**
     * Lock and verify the current draft, independent approval and validation against the live baseline,
     * including the current Group constraints on rollback. Return the server-built manifest only.
     */
    Optional<ReleaseManifest> lockApproved(String credential, long draftId, String approval);

    /** Current authenticated acknowledgements of the full manifest digest, excluding failed or revoked deliveries. */
    Set<Ready> lockReadiness(Workspace workspace, String releaseId);
}
