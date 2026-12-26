package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.configuration.application.service.ReviewBaseline;
import com.deepcommerce.configuration.application.service.ApprovalAuthority.Operation;
import com.deepcommerce.configuration.application.service.ApprovalService;
import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnershipRepository;
import com.deepcommerce.configuration.domain.ownership.ConfigurationDraftScope;
import com.deepcommerce.configuration.domain.repository.ConfigEntryRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class ApprovalEntryBoundaryTest {
    private static final String API = "/internal/management/configuration-drafts";
    private final VerifiedAdminIdentityClient identities = mock(VerifiedAdminIdentityClient.class);
    private final ConfigEntryOwnershipRepository owners = mock(ConfigEntryOwnershipRepository.class);
    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();

    private void grant() {
        var active = TransactionScope.builder().tenantId("T").maisonId("M").marketId("CN")
                .sellingEntityId("seller").build();
        when(identities.authenticate("Bearer fixture")).thenReturn(UserContext.builder().userId("author")
                .activeTransactionScope(active).roles(Set.of("sys_admin")).build());
        var assignment = new ConfigurationDraftAssignments.Grant("author",
                new ConfigurationDraftScope(active.tenantId(), active.maisonId()));
        beans.registerSingleton("assignments", (ConfigurationDraftAssignments) () ->
                Optional.of(new ConfigurationDraftAssignments.Snapshot(Set.of(assignment))));
    }

    private <T> void primary(Class<T> type, T value) {
        var definition = new RootBeanDefinition(type);
        definition.setInstanceSupplier(() -> value);
        definition.setPrimary(true);
        beans.registerBeanDefinition("preferred", definition);
    }

    private ManagementApprovalAuthority authority() {
        return new ManagementApprovalAuthority(identities, beans.getBeanProvider(ConfigurationDraftAssignments.class),
                owners, beans.getBeanProvider(ConfigurationReviewSource.class), beans.getBeanProvider(ReviewBaseline.class));
    }

    @Test void primaryAssignmentCannotHideConflictingSourceOnDraftOrApproval() {
        grant();
        primary(ConfigurationDraftAssignments.class, beans.getBean("assignments", ConfigurationDraftAssignments.class));
        var reviews = mock(ConfigurationReviewSource.class);
        beans.registerSingleton("reviews", reviews);
        var drafts = new ManagementConfigurationDrafts(identities, beans.getBeanProvider(ConfigurationDraftAssignments.class),
                mock(ConfigEntryRepository.class), owners, mock(PlatformTransactionManager.class));
        unavailable(() -> drafts.findActiveDraft("Bearer fixture", 1));
        unavailable(() -> authority().authorizeAndLock("Bearer fixture", 1, Operation.SUBMIT));
        verifyNoInteractions(owners, reviews);
    }

    @Test void primaryReviewCannotSelectTheValidationOrBaselineForPublication() {
        grant();
        var first = mock(ConfigurationReviewSource.class);
        var other = mock(ConfigurationReviewSource.class);
        beans.registerSingleton("reviews", first);
        primary(ConfigurationReviewSource.class, other);
        beans.registerSingleton("baseline", mock(ReviewBaseline.class));
        for (var action : Operation.values()) {
            unavailable(() -> authority().authorizeAndLock("Bearer fixture", 1, action));
        }
        verifyNoInteractions(owners, first, other);
    }

    @Test void absentOrAmbiguousReleaseOwnerNeverFallsBackToValidationEvidence() {
        grant();
        var reviews = mock(ConfigurationReviewSource.class);
        beans.registerSingleton("reviews", reviews);
        for (var action : Operation.values()) {
            unavailable(() -> authority().authorizeAndLock("Bearer fixture", 1, action));
        }
        var first = mock(ReviewBaseline.class);
        var second = mock(ReviewBaseline.class);
        beans.registerSingleton("baseline", first);
        primary(ReviewBaseline.class, second);
        for (var action : Operation.values()) {
            unavailable(() -> authority().authorizeAndLock("Bearer fixture", 1, action));
        }
        verifyNoInteractions(owners, reviews, first, second);
    }

    @Test void typedFieldsNeverCoerceNumbersOrBooleansIntoSubjectsOrDraftContent() throws Exception {
        var approvals = mock(ApprovalService.class);
        var drafts = mock(ManagementConfigurationDrafts.class);
        var mvc = standaloneSetup(new ManagementApprovalEndpoint(approvals, new ObjectMapper()),
                new ManagementConfigurationDraftEndpoint(drafts, new ObjectMapper())).build();
        for (var input : java.util.Map.of(
                API, "{\"key\":\"payment\",\"value\":true}",
                API + "/1/approvals", "{\"expectedVersion\":0,\"reason\":123}",
                API + "/1/approvals/APR/decisions", "{\"expectedStep\":0,\"action\":\"DELEGATE\",\"delegatee\":42}"
        ).entrySet()) {
            mvc.perform(post(input.getKey()).header("Authorization", "Bearer fixture").header("X-Channel", "ADMIN")
                            .contentType("application/json").content(input.getValue()))
                    .andExpect(status().isBadRequest()).andExpect(header().string("Cache-Control", "no-store"));
        }
        verifyNoInteractions(approvals, drafts);
    }

    private static void unavailable(Runnable action) {
        var failure = assertThrows(DcException.class, action::run);
        assertEquals(DcErrorCode.INTERNAL_ERROR, failure.getErrorCode());
        assertTrue(failure.isRetryable());
    }
}
