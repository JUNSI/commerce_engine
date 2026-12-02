package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Caller;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import com.deepcommerce.saga.domain.repository.SagaStepRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Persistence boundary for scoped Saga instances. Workflow admission and execution are separate. */
@Service
@Profile("commerce-api")
public class CommerceSagaOwnershipOperations {
    private final CommerceOwnershipOperations commerce;
    private final SagaInstanceRepository instances;
    private final SagaInstanceOwnershipRepository ownership;
    private final SagaStepRepository steps;

    CommerceSagaOwnershipOperations(CommerceOwnershipOperations commerce, SagaInstanceRepository instances,
            SagaInstanceOwnershipRepository ownership, SagaStepRepository steps) {
        this.commerce = commerce;
        this.instances = instances;
        this.ownership = ownership;
        this.steps = steps;
    }

    @Transactional
    public SagaInstance saveNewInstance(Caller caller, TransactionScope scope, SagaInstance instance) {
        commerce.requireAssignment(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        if (instance == null || instance.getId() != null || instance.getVersion() != null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        SagaInstance saved = instances.save(instance);
        ownership.save(new SagaInstanceOwnership(saved.getId(), scope));
        return saved;
    }

    @Transactional(readOnly = true)
    public SagaInstance findInstance(Caller caller, TransactionScope scope, long instanceId) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        return requireOwnedInstance(scope, instanceId);
    }

    @Transactional(readOnly = true)
    public Page<SagaInstance> pageInstances(Caller caller, TransactionScope scope, Pageable page) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        return ownership.pageOwnedInstances(scope, page);
    }

    @Transactional(readOnly = true)
    public List<SagaStep> findSteps(Caller caller, TransactionScope scope, long instanceId) {
        CommerceOwnershipOperations.requireTenant(CommerceOwnershipOperations.requireServiceTenant(caller), scope);
        requireOwnedInstance(scope, instanceId);
        return steps.findBySagaInstanceIdOrderByStepOrderAsc(instanceId);
    }

    private SagaInstance requireOwnedInstance(TransactionScope scope, long instanceId) {
        return ownership.findOwnedInstance(scope, instanceId)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND));
    }
}
