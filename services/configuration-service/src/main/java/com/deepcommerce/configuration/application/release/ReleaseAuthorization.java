package com.deepcommerce.configuration.application.release;

import com.deepcommerce.configuration.application.release.ReleaseAuthority.Operation;
import com.deepcommerce.configuration.application.release.ReleaseAuthority.Publisher;
import com.deepcommerce.platform.release.ReleaseManifest;

import java.util.Optional;

/** Publisher and approval checks are independent of workload delivery credentials. */
public interface ReleaseAuthorization {
    /** Lock the scoped draft first and resolve the publisher for this operation from a verified credential. */
    Optional<Publisher> lockPublisher(String credential, long draftId, Operation operation);

    /**
     * Lock and verify the current draft, independent approval and validation against the live baseline,
     * including the current Group constraints on rollback. Return the server-built manifest only.
     */
    Optional<ReleaseManifest> lockApproved(String credential, long draftId, String approval);
}
