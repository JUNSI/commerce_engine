package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DataPermissionServiceTest {
    private record Row(String store, String channel) {
    }

    private final DataPermissionService permissions = new DataPermissionService();

    @AfterEach
    void clearCaller() {
        UserContext.clear();
    }

    @Test
    void missingOrEmptyBusinessScopesCannotGrantAccessEvenToGroupAdministrators() {
        var row = new Row("store-a", "WEB");
        assertResultIsDenied(row);

        UserContext.set(UserContext.builder().userId("fixture-group-user").roles(Set.of("sys_admin"))
                .channelScope(Set.of()).build());
        assertResultIsDenied(row);
    }

    @Test
    void scopeWithoutAnActorIsNotAnAuthorization() {
        UserContext.set(UserContext.builder().userId(" ").roles(Set.of("sys_admin"))
                .storeScope(Set.of("store-a")).channelScope(Set.of("WEB")).build());
        assertResultIsDenied(new Row("store-a", "WEB"));
    }

    @Test
    void directLookupsAndListsRequireTheSameExactAssignedScope() {
        var included = new Row("store-a", "WEB");
        var elsewhere = new Row("store-b", "BOUTIQUE");
        var unresolved = new Row(null, null);
        var rows = List.of(included, elsewhere, unresolved, new Row(" ", " "));
        UserContext.set(UserContext.builder().userId("fixture-assigned-user").roles(Set.of("sys_admin"))
                .storeScope(Set.of("store-a")).channelScope(Set.of("WEB")).build());

        assertThat(permissions.canAccessStore(included.store())).isTrue();
        assertThat(permissions.canAccessChannel(included.channel())).isTrue();
        assertThat(permissions.canAccessStore(elsewhere.store())).isFalse();
        assertThat(permissions.canAccessChannel("web")).isFalse();
        assertThat(permissions.canAccessStore(unresolved.store())).isFalse();
        assertThat(permissions.canAccessChannel(unresolved.channel())).isFalse();
        assertThat(permissions.filterByStore(rows, Row::store)).containsExactly(included);
        assertThat(permissions.filterByChannel(rows, Row::channel)).containsExactly(included);
    }

    private void assertResultIsDenied(Row row) {
        assertThat(permissions.canAccessStore(row.store())).isFalse();
        assertThat(permissions.canAccessChannel(row.channel())).isFalse();
        assertThat(permissions.filterByStore(List.of(row), Row::store)).isEmpty();
        assertThat(permissions.filterByChannel(List.of(row), Row::channel)).isEmpty();
    }
}
