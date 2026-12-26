package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.configuration.application.release.JdbcReleaseAuthority;
import com.deepcommerce.configuration.application.release.JdbcReleaseAuthority.WorkloadIdentity;
import com.deepcommerce.configuration.application.release.ReleaseActivationService;
import com.deepcommerce.configuration.application.release.ReleaseAuthorization;
import com.deepcommerce.configuration.application.service.ApprovalPublicationCheck;
import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** Internal Management services only. No HTTP command or transport identity is supplied here. */
@Configuration(proxyBeanMethods = false)
@Profile("management-api & !management-worker")
@ConditionalOnProperty(name = {"ce.configuration-drafts.http.enabled", "ce.configuration-drafts.approvals.enabled",
        "ce.management.release.enabled"}, havingValue = "true")
class ManagementReleaseConfiguration {
    @Bean
    JdbcReleaseAuthority managementDeliveryAuthority(ObjectProvider<JdbcTemplate> databases,
            ObjectProvider<PlatformTransactionManager> managers, ListableBeanFactory beans,
            ObjectProvider<WorkloadIdentity> workloads) {
        return new JdbcReleaseAuthority(one(databases), one(managers), publisher(beans), one(workloads));
    }

    @Bean
    ReleaseActivationService managementReleaseActivation(ObjectProvider<JdbcTemplate> databases,
            ObjectProvider<PlatformTransactionManager> managers, ObjectProvider<JdbcReleaseAuthority> deliveries,
            ObjectProvider<ApprovalPublicationCheck> approvals) {
        return new ReleaseActivationService(one(databases), one(managers), one(deliveries),
                one(approvals)::requirePublishable);
    }

    // JdbcReleaseAuthority also implements ReleaseAuthorization. Exclude only this factory's own
    // product before instantiation, so a missing upstream cannot recursively resolve to itself.
    private static ReleaseAuthorization publisher(ListableBeanFactory beans) {
        var names = BeanFactoryUtils.beanNamesForTypeIncludingAncestors(beans, ReleaseAuthorization.class);
        var upstream = java.util.Arrays.stream(names).filter(name -> !name.equals("managementDeliveryAuthority")).toList();
        if (upstream.size() != 1) throw new IllegalStateException("Exactly one Management release dependency is required");
        return beans.getBean(upstream.get(0), ReleaseAuthorization.class);
    }

    // A primary bean cannot resolve conflicting trust sources.
    private static <T> T one(ObjectProvider<T> candidates) {
        var values = candidates.stream().limit(2).toList();
        if (values.size() != 1) throw new IllegalStateException("Exactly one Management release dependency is required");
        return values.get(0);
    }
}
