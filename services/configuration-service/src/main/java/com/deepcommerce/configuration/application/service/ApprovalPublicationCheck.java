package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.application.service.ApprovalAuthority.Publication;

/** Recheck the exact approved candidate inside the caller's writable Management transaction. */
@FunctionalInterface
public interface ApprovalPublicationCheck {
    void requirePublishable(String authorization, Publication candidate);
}
