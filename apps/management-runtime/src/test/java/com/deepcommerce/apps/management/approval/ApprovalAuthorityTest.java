package com.deepcommerce.apps.management.approval;

import com.deepcommerce.configuration.adapter.web.ApprovalController;
import com.deepcommerce.configuration.application.service.ApprovalAuthority;
import com.deepcommerce.configuration.application.service.ApprovalAuthority.*;
import com.deepcommerce.configuration.application.service.ApprovalService;
import com.deepcommerce.configuration.domain.entity.ApprovalInstance;
import com.deepcommerce.configuration.domain.entity.ApprovalStep;
import com.deepcommerce.configuration.domain.repository.ApprovalInstanceRepository;
import com.deepcommerce.configuration.domain.repository.ApprovalStepRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;

import static com.deepcommerce.configuration.application.service.ApprovalAuthority.Operation.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApprovalAuthorityTest {
    private final LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
    private EmbeddedDatabase db;
    private ApprovalInstanceRepository instances;
    private ApprovalStepRepository steps;
    private ApprovalService service;
    private TransactionTemplate transactions;
    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    private final List<Stage> chain = List.of(new Stage("reviewer", null, 24));
    private Revision current = revision("T1", "a", "live-1", "b", chain);

    private static Revision revision(String tenant, String content, String baseline, String validation, List<Stage> stages) {
        return new Revision(42, tenant, "M1", 7, content.repeat(64), baseline, validation.repeat(64),
                true, "PAYMENT", stages);
    }

    @BeforeEach
    void setup() {
        db = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        initialize(db, Map.of("hibernate.hbm2ddl.auto", "create-drop"));
    }

    void initialize(javax.sql.DataSource dataSource, Map<String, String> properties) {
        factory.setDataSource(dataSource);
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setManagedTypes(PersistenceManagedTypes.of(ApprovalInstance.class.getName(), ApprovalStep.class.getName()));
        factory.setJpaPropertyMap(properties);
        factory.afterPropertiesSet();
        var emf = factory.getObject();
        var repositories = new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(emf));
        instances = repositories.getRepository(ApprovalInstanceRepository.class);
        steps = repositories.getRepository(ApprovalStepRepository.class);
        transactions = new TransactionTemplate(new JpaTransactionManager(emf));
        ApprovalAuthority fixture = (credential, id, operation) -> {
            String actor = switch (credential) {
                case "session-A", "another-session-A" -> "author";
                case "session-B" -> "reviewer-B";
                case "session-C" -> "reviewer-C";
                case "session-D" -> "viewer";
                default -> null;
            };
            if (actor == null) return Optional.empty();
            lockDraft(id);
            return Optional.of(new Access(actor, Set.of(actor.equals("viewer") ? "viewer" : "reviewer"),
                    Set.of(new Delegation("reviewer-C", "reviewer"), new Delegation("author", "reviewer")), current));
        };
        beans.registerSingleton("fixture", fixture);
        service = new ApprovalService(instances, steps, beans.getBeanProvider(ApprovalAuthority.class));
    }

    void lockDraft(long id) {
        // The MySQL fixture supplies the draft row lock required by ApprovalAuthority.
    }

    @AfterEach
    void close() {
        factory.destroy();
        if (db != null) db.shutdown();
    }

    ApprovalInstance submit() {
        return transactions.execute(tx -> service.submit("session-A", 42, 7, "fixture"));
    }

    private ApprovalInstance decide(String session, String number, Operation action, String delegatee) {
        return transactions.execute(tx -> service.decide(session, 42, number, 0, action, delegatee, "fixture"));
    }

    private void publish(String number) {
        transactions.executeWithoutResult(tx -> service.requirePublishable("session-B", 42, number));
    }

    private void denied(Runnable action) {
        assertEquals(DcErrorCode.FORBIDDEN, assertThrows(DcException.class, action::run).getErrorCode());
    }

    private void conflict(Runnable action) {
        assertEquals(DcErrorCode.CONFLICT, assertThrows(DcException.class, action::run).getErrorCode());
    }

    @Test
    void noAuthorityAndAmbiguousAuthorityFailClosed() {
        var missing = new ApprovalService(instances, steps,
                new DefaultListableBeanFactory().getBeanProvider(ApprovalAuthority.class));
        assertThrows(DcException.class, () -> missing.submit("session-A", 42, 7, ""));
        beans.registerSingleton("another", (ApprovalAuthority) (token, id, operation) -> Optional.empty());
        assertThrows(DcException.class, this::submit);
        assertEquals(0, instances.count());
    }

    @Test
    void primaryBeanCannotHideCompetingApprovalAuthorities() {
        var primary = new org.springframework.beans.factory.support.RootBeanDefinition(ApprovalAuthority.class);
        primary.setPrimary(true);
        primary.setInstanceSupplier(() -> beans.getBean("fixture", ApprovalAuthority.class));
        beans.registerBeanDefinition("preferred", primary);
        var failure = assertThrows(DcException.class, this::submit);
        assertEquals(DcErrorCode.INTERNAL_ERROR, failure.getErrorCode());
        assertEquals(0, instances.count());
    }

    @Test
    void identityIsCanonicalAndDelegationCannotGrantSelfApprovalOrAdditionalRoles() {
        var instance = submit();
        String number = instance.getInstanceNo();
        assertEquals("author", instance.getInitiator());
        conflict(this::submit);
        for (var action : List.of(APPROVE, REJECT, DELEGATE)) {
            denied(() -> decide("another-session-A", number, action, action == DELEGATE ? "reviewer-C" : null));
        }
        denied(() -> decide("session-D", number, APPROVE, null));
        denied(() -> decide("unknown", number, APPROVE, null));
        denied(() -> decide("session-B", number, DELEGATE, "author"));
        denied(() -> decide("session-B", number, DELEGATE, "outsider"));
        decide("session-B", number, DELEGATE, "reviewer-C");
        denied(() -> decide("session-B", number, APPROVE, null));
        assertEquals("APPROVED", decide("session-C", number, APPROVE, null).getStatus());
        conflict(() -> decide("session-C", number, REJECT, null));
        assertEquals("reviewer-C", steps.findByInstanceIdOrderByStepOrderAsc(instance.getId()).get(0).getAssignee());
    }

    @Test
    void sameDraftIdInAnotherWorkspaceCannotConsumeOrSupersedeApproval() {
        var first = submit();
        var initial = current;
        current = revision("T2", "a", "live-1", "b", chain);
        denied(() -> decide("session-B", first.getInstanceNo(), APPROVE, null));
        submit();
        current = initial;
        assertEquals("APPROVED", decide("session-B", first.getInstanceNo(), APPROVE, null).getStatus());
    }

    @Test
    void changingContentBaselineValidationOrChainRequiresFreshReview() {
        var number = submit().getInstanceNo();
        conflict(() -> publish(number));
        decide("session-B", number, APPROVE, null);
        publish(number);
        for (var changed : List.of(revision("T1", "c", "live-1", "b", chain),
                revision("T1", "a", "live-2", "b", chain), revision("T1", "a", "live-1", "d", chain),
                revision("T1", "a", "live-1", "b", List.of(new Stage("finance", null, 12))))) {
            current = changed;
            conflict(() -> publish(number));
        }
    }

    private void verify(Publication candidate) {
        transactions.executeWithoutResult(tx -> service.requirePublishable("session-B", candidate));
    }

    @Test
    void publicationRequiresAnExplicitInitialBaselineAndWritableTransaction() {
        current = revision("T1", "a", null, "b", chain);
        denied(this::submit);
        current = revision("T1", "a", ApprovalAuthority.INITIAL_BASELINE, "b", chain);
        String number = submit().getInstanceNo();
        var initial = new Publication("reviewer-B", "T1", "M1", 42, 7, number,
                current.contentSha256(), null, current.validationSha256());
        conflict(() -> verify(initial));
        decide("session-B", number, APPROVE, null);
        denied(() -> service.requirePublishable("session-B", initial));
        var readOnly = new TransactionTemplate(transactions.getTransactionManager());
        readOnly.setReadOnly(true);
        denied(() -> readOnly.executeWithoutResult(tx -> service.requirePublishable("session-B", initial)));
        verify(initial);
        conflict(() -> verify(new Publication("reviewer-B", "T1", "M1", 42, 7, number,
                current.contentSha256(), ApprovalAuthority.INITIAL_BASELINE, current.validationSha256())));
        current = revision("T1", "a", "c".repeat(64), "b", chain);
        conflict(() -> verify(initial));
    }

    @Test
    void publicationMustMatchPublisherWorkspaceAndEveryApprovedManifestField() {
        String base = "c".repeat(64);
        current = revision("T1", "a", base, "b", chain);
        String number = submit().getInstanceNo();
        decide("session-B", number, APPROVE, null);
        String content = current.contentSha256();
        String validation = current.validationSha256();
        verify(new Publication("reviewer-B", "T1", "M1", 42, 7, number, content, base, validation));
        for (var foreign : List.of(
                new Publication("reviewer-C", "T1", "M1", 42, 7, number, content, base, validation),
                new Publication("reviewer-B", "T2", "M1", 42, 7, number, content, base, validation),
                new Publication("reviewer-B", "T1", "m1", 42, 7, number, content, base, validation),
                new Publication("reviewer-B", "T1", "M1", 42, 7, "APR-other", content, base, validation))) {
            denied(() -> verify(foreign));
        }
        for (var stale : List.of(
                new Publication("reviewer-B", "T1", "M1", 42, 8, number, content, base, validation),
                new Publication("reviewer-B", "T1", "M1", 42, 7, number, validation, base, validation),
                new Publication("reviewer-B", "T1", "M1", 42, 7, number, content, null, validation),
                new Publication("reviewer-B", "T1", "M1", 42, 7, number, content, content, validation),
                new Publication("reviewer-B", "T1", "M1", 42, 7, number, content, base, content))) {
            conflict(() -> verify(stale));
        }
    }

    @Test
    void newRevisionSupersedesPendingReviewAndInvalidValidationCannotBeSubmitted() {
        var original = submit();
        current = revision("T1", "c", "live-1", "b", chain);
        conflict(() -> decide("session-B", original.getInstanceNo(), APPROVE, null));
        var replacement = submit();
        assertEquals("SUPERSEDED", instances.findById(original.getId()).orElseThrow().getStatus());
        assertEquals("PENDING", replacement.getStatus());
        current = new Revision(42, "T1", "M1", 8, "c".repeat(64), "live-1", "b".repeat(64),
                false, "PAYMENT", chain);
        denied(() -> transactions.execute(tx -> service.submit("session-A", 42, 8, "")));
        denied(() -> decide("session-B", replacement.getInstanceNo(), APPROVE, null));
        assertEquals(2, instances.count());
    }

    @Test
    void explicitlyAssignedAuthorAndExpiredReviewAreRefused() {
        current = revision("T1", "a", "live-1", "b", List.of(new Stage("reviewer", "author", 1)));
        denied(this::submit);
        current = revision("T1", "a", "live-1", "b", chain);
        var pending = submit();
        transactions.executeWithoutResult(tx -> instances.findById(pending.getId()).orElseThrow()
                .setExpiresAt(java.time.LocalDateTime.of(2000, 1, 1, 0, 0)));
        conflict(() -> decide("session-B", pending.getInstanceNo(), APPROVE, null));
        submit();
        assertEquals("EXPIRED", instances.findById(pending.getId()).orElseThrow().getStatus());
    }

    @Test
    void staleStepCannotAdvanceTheFollowingStage() {
        current = revision("T1", "a", "live-1", "b", List.of(new Stage("reviewer", "reviewer-B", 1),
                new Stage("reviewer", "reviewer-C", 2)));
        String number = submit().getInstanceNo();
        denied(() -> decide("session-C", number, APPROVE, null));
        assertEquals(1, decide("session-B", number, APPROVE, null).getCurrentStep());
        conflict(() -> decide("session-B", number, APPROVE, null));
        transactions.executeWithoutResult(tx -> service.decide("session-C", 42, number, 1, APPROVE, null, ""));
        publish(number);
    }

    @Test
    void approvedHeaderCannotReplaceMissingOrInconsistentStepEvidence() {
        var instance = submit();
        var number = instance.getInstanceNo();
        decide("session-B", number, APPROVE, null);
        publish(number);
        var id = instance.getId();
        java.util.function.Consumer<java.util.function.Consumer<ApprovalStep>> change = edit ->
                transactions.executeWithoutResult(tx -> edit.accept(
                        steps.findByInstanceIdOrderByStepOrderAsc(id).get(0)));
        change.accept(step -> step.setAssignee("author"));
        conflict(() -> publish(number));
        change.accept(step -> {
            step.setAssignee("reviewer-B");
            step.setAction("REJECTED");
        });
        conflict(() -> publish(number));
        change.accept(step -> {
            step.setAction("APPROVED");
            step.setDelegatee("reviewer-C");
        });
        conflict(() -> publish(number));
        change.accept(step -> {
            step.setDelegatee(null);
            step.setDecidedAt(step.getDueAt());
        });
        conflict(() -> publish(number));
        transactions.executeWithoutResult(tx -> steps.deleteAll());
        conflict(() -> publish(number));
    }

    @Test
    void incompletePriorStageCannotAdvanceOrPublish() {
        current = revision("T1", "a", "live-1", "b", List.of(new Stage("reviewer", "reviewer-B", 1),
                new Stage("reviewer", "reviewer-C", 2)));
        var instance = submit();
        var number = instance.getInstanceNo();
        decide("session-B", number, APPROVE, null);
        transactions.executeWithoutResult(tx -> steps.findByInstanceIdOrderByStepOrderAsc(instance.getId())
                .get(0).setStatus("WAITING"));
        conflict(() -> transactions.executeWithoutResult(tx ->
                service.decide("session-C", 42, number, 1, APPROVE, null, "")));
        assertEquals("PENDING", instances.findById(instance.getId()).orElseThrow().getStatus());
        transactions.executeWithoutResult(tx -> steps.findByInstanceIdOrderByStepOrderAsc(instance.getId())
                .get(0).setStatus("APPROVED"));
        transactions.executeWithoutResult(tx -> service.decide("session-C", 42, number, 1, APPROVE, null, ""));
        publish(number);
        transactions.executeWithoutResult(tx -> instances.findById(instance.getId()).orElseThrow().setCurrentStep(0));
        conflict(() -> publish(number));
    }

    @Test
    void delegatedDecisionMustRetainItsActualReviewerAtPublication() {
        current = revision("T1", "a", "live-1", "b", List.of(new Stage("reviewer", "reviewer-B", 24)));
        var instance = submit();
        String number = instance.getInstanceNo();
        decide("session-B", number, DELEGATE, "reviewer-C");
        decide("session-C", number, APPROVE, null);
        publish(number);
        transactions.executeWithoutResult(tx -> steps.findByInstanceIdOrderByStepOrderAsc(instance.getId())
                .get(0).setDelegatee(null));
        conflict(() -> publish(number));
    }

    @Test
    void concurrentApprovalAndRejectionCommitExactlyOneMatchingOutcome() throws Exception {
        var instance = submit();
        var pool = Executors.newFixedThreadPool(2);
        var barrier = new CyclicBarrier(2);
        try {
            var futures = new ArrayList<Future<String>>();
            for (var action : List.of(APPROVE, REJECT)) {
                futures.add(pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    try {
                        return decide(action == APPROVE ? "session-B" : "session-C", instance.getInstanceNo(),
                                action, null).getStatus();
                    } catch (DcException failure) {
                        return failure.getErrorCode().name();
                    }
                }));
            }
            var results = List.of(futures.get(0).get(10, TimeUnit.SECONDS), futures.get(1).get(10, TimeUnit.SECONDS));
            var outcome = instances.findById(instance.getId()).orElseThrow().getStatus();
            assertTrue(Set.of("APPROVED", "REJECTED").contains(outcome));
            assertEquals(1, Collections.frequency(results, "CONFLICT"));
            assertEquals(1, Collections.frequency(results, outcome));
            var step = steps.findByInstanceIdOrderByStepOrderAsc(instance.getId()).get(0);
            assertEquals(outcome, step.getStatus());
            assertEquals(outcome, step.getAction());
            assertEquals("APPROVED".equals(outcome) ? "reviewer-B" : "reviewer-C", step.getAssignee());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void standaloneHttpCannotTrustSubmittedActorOrReadAnotherWorkspace() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new ApprovalController()).build();
        for (var suffix : List.of("", "/APR/approve", "/APR/reject", "/APR/delegate")) {
            mvc.perform(post("/api/v1/approvals" + suffix).header("X-Roles", "sys_admin")
                    .contentType("application/json").content("{\"actor\":\"reviewer-B\",\"initiator\":\"author\"}"))
                    .andExpect(status().isForbidden());
        }
        for (var suffix : List.of("", "/APR", "/APR/steps")) {
            mvc.perform(get("/api/v1/approvals" + suffix)).andExpect(status().isForbidden());
        }
    }
}
