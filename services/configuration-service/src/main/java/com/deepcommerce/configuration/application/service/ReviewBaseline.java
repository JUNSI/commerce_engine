package com.deepcommerce.configuration.application.service;

/** Internal release-owner port. The caller has already authorized and locked this workspace's draft. */
@FunctionalInterface
public interface ReviewBaseline {
    /**
     * Hold the release head until the caller's writable transaction ends. Only a provisioned,
     * never-activated workspace may return ApprovalAuthority.INITIAL_BASELINE.
     */
    String lockReviewBaseline(String tenant, String maison);
}
