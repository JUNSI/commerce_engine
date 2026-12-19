package com.deepcommerce.configuration.domain.governance;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.Test;

import java.util.*;

import static com.deepcommerce.configuration.domain.governance.ConfigDefinition.*;
import static com.deepcommerce.configuration.domain.governance.ConfigScope.Level.*;
import static com.deepcommerce.configuration.domain.governance.ConfigurationCatalog.*;
import static com.deepcommerce.configuration.domain.governance.ConfigurationCatalog.Action.*;
import static com.deepcommerce.configuration.domain.governance.EffectiveConfigResolver.*;
import static com.deepcommerce.configuration.domain.governance.EffectiveConfigResolver.Availability.*;
import static org.junit.jupiter.api.Assertions.*;

class ConfigurationCatalogTest {
    private static final String KEY = "checkout.mode";
    private static final Set<String> VALUES = Set.of("STANDARD", "ASSISTED");
    private static final Grant READY_BOTH = new Grant(READY, VALUES);
    private static final ConfigScope A = new ConfigScope("tenant", "A", null, null, null);
    private static final ConfigScope B = new ConfigScope("tenant", "B", null, null, null);
    private static final ConfigScope WEB = channel(A, "WEB");
    private static final ConfigDefinition POLICY = new ConfigDefinition(KEY, Owner.MAISON_BUSINESS, Type.CHOICE,
            Risk.HIGH, Set.of(MAISON, CHANNEL, INSTANCE, STORE), VALUES, null, false);

    private static ConfigScope channel(ConfigScope maison, String id) {
        return new ConfigScope(maison.tenant(), maison.maison(), id, null, null);
    }

    private static Assignment assignment(String id, ConfigScope target, Action action) {
        return new Assignment(id, target, KEY, action);
    }

    private static EffectiveConfigResolver resolver(Map<ConfigScope, Grant> grants, Map<ConfigScope, Setting> values) {
        return new EffectiveConfigResolver(POLICY, "release-8", grants, Set.of(A, B), values);
    }

    private static ConfigurationCatalog catalog(EffectiveConfigResolver resolver, Assignment... assignments) {
        return new ConfigurationCatalog("release-8", List.of(resolver), Set.of(assignments));
    }

    private static void forbidden(Runnable operation) {
        assertEquals(DcErrorCode.FORBIDDEN, assertThrows(DcException.class, operation::run).getErrorCode());
    }

    @Test
    void reservedTenantAndAmbiguousWorkspaceIdentifiersCannotEnterTheCatalog() {
        assertThrows(IllegalArgumentException.class, () -> new ConfigScope("default", "M", null, null, null));
        assertEquals("default", new ConfigScope("T", "default", null, null, null).maison());
        for (String invalid : new String[]{null, "", "*", "A*B", " A", "A ", "A\nB", "\uD800"}) {
            assertThrows(IllegalArgumentException.class, () -> new ConfigScope(invalid, "M", null, null, null));
            assertThrows(IllegalArgumentException.class, () -> new ConfigScope("T", invalid, null, null, null));
        }
        assertEquals("x".repeat(128), Setting.value("x".repeat(128)).value());
    }

    @Test
    void tenantAndMaisonUseUnicodeCodePointsWithoutTruncatingOrNormalizing() {
        for (String unit : List.of("x", "珠", "𠀀")) {
            String max = unit.repeat(64);
            String tooLong = max + unit;
            var scope = new ConfigScope(max, max, "WEB", "001", null);
            assertEquals(max, scope.tenant());
            assertEquals(max, scope.maison());
            assertEquals(new ConfigScope(max, max, null, null, null), scope.parent().parent());
            assertThrows(IllegalArgumentException.class, () -> new ConfigScope(tooLong, max, null, null, null));
            assertThrows(IllegalArgumentException.class, () -> new ConfigScope(max, tooLong, "WEB", null, null));
        }
    }

    @Test
    void sameNumberCannotTransferReadEditOrExecutionBetweenStoresAndChannelInstances() {
        var instance = new ConfigScope("tenant", "A", "WEB", "001", null);
        var otherChannel = new ConfigScope("tenant", "A", "APP", "001", null);
        var sibling = new ConfigScope("tenant", "A", "WEB", "002", null);
        var store = new ConfigScope("tenant", "A", null, null, "001");
        var otherStore = new ConfigScope("tenant", "A", null, null, "002");
        var targets = List.of(instance, otherChannel, sibling, store, otherStore);
        var grants = new HashMap<ConfigScope, Grant>();
        for (var target : targets) {
            for (var scope = target; scope != null; scope = scope.parent()) grants.put(scope, READY_BOTH);
        }
        var resolver = resolver(grants, Map.of(A, Setting.value("STANDARD"), instance, Setting.value("ASSISTED")));
        for (var allowed : targets) {
            var catalog = catalog(resolver, assignment("operator", allowed, VIEW),
                    assignment("operator", allowed, CONFIGURE), assignment("operator", allowed, EXECUTE));
            var expected = allowed.equals(instance) ? "ASSISTED" : "STANDARD";
            assertEquals(expected, catalog.requireExecution("operator", allowed, KEY, "release-8").value());
            assertEquals(expected, catalog.matrix("operator", List.of(allowed), List.of(KEY)).get(0).effective().value());
            assertEquals(State.DISABLED, catalog.validateDraft("operator", allowed, KEY, "release-8",
                    Optional.of(Setting.off())).state());
            for (var denied : targets) {
                if (denied.equals(allowed)) continue;
                forbidden(() -> catalog.matrix("operator", List.of(allowed, denied), List.of(KEY)));
                forbidden(() -> catalog.validateDraft("operator", denied, KEY, "release-8", Optional.of(Setting.off())));
                forbidden(() -> catalog.requireExecution("operator", denied, KEY, "release-8"));
            }
        }
    }

    @Test
    void sixCellMatrixExplainsSourceWithoutCrossingBrands() {
        var pos = channel(A, "POS");
        var app = channel(A, "APP");
        var webB = channel(B, "WEB");
        var posB = channel(B, "POS");
        var appB = channel(B, "APP");
        var scopes = List.of(WEB, pos, app, webB, posB, appB);
        var grants = Map.of(A, READY_BOTH, B, READY_BOTH, WEB, READY_BOTH, pos, READY_BOTH,
                app, READY_BOTH, webB, READY_BOTH, posB, new Grant(UNSUPPORTED, VALUES),
                appB, new Grant(TEMPORARILY_UNAVAILABLE, VALUES));
        var resolver = resolver(grants, Map.of(A, Setting.value("STANDARD"), pos,
                Setting.value("ASSISTED"), app, Setting.off()));
        var catalog = catalog(resolver, scopes.stream().map(s -> assignment("reader", s, VIEW))
                .toArray(Assignment[]::new));
        var cells = catalog.matrix("reader", scopes, List.of(KEY));
        assertEquals(List.of(State.INHERITED, State.OVERRIDDEN, State.DISABLED, State.UNSET,
                State.UNSUPPORTED, State.UNAVAILABLE), cells.stream().map(c -> c.effective().state()).toList());
        assertEquals(A, cells.get(0).effective().source());
        assertEquals("STANDARD", cells.get(0).effective().value());
        assertEquals("ASSISTED", cells.get(1).effective().value());
        assertNull(cells.get(3).effective().value());
        assertEquals(Reason.PLATFORM_UNAVAILABLE, cells.get(5).effective().reason());
        assertEquals(cells, catalog.matrix("reader", scopes, List.of(KEY)));
        assertThrows(UnsupportedOperationException.class, cells::clear);
    }

    @Test
    void unassignedOrWrongTenantNeverGetsPartialMatrixOrImplicitTradeRights() {
        var sameNumber = new ConfigScope("other", "A", "WEB", null, null);
        var catalog = catalog(resolver(Map.of(A, READY_BOTH, WEB, READY_BOTH), Map.of(A, Setting.value("STANDARD"))),
                assignment("group", WEB, VIEW), assignment("editor", WEB, CONFIGURE),
                assignment("exception", WEB, EXCEPTION));
        forbidden(() -> catalog.matrix("group", List.of(WEB, sameNumber), List.of(KEY)));
        forbidden(() -> catalog.matrix("group", List.of(channel(B, "WEB")), List.of(KEY)));
        forbidden(() -> catalog.matrix("group", List.of(WEB), List.of("unknown")));
        for (var subject : List.of("group", "editor", "exception", "nobody")) {
            forbidden(() -> catalog.requireExecution(subject, WEB, KEY, "release-8"));
        }
        forbidden(() -> catalog.validateDraft("group", WEB, KEY, "release-8", Optional.of(Setting.off())));
    }

    @Test
    void resourceGrantActivationAndExecutionAreIndependent() {
        var disabled = new EffectiveConfigResolver(POLICY, "release-8", Map.of(A, READY_BOTH, WEB, READY_BOTH),
                Set.of(), Map.of(A, Setting.value("STANDARD")));
        var catalog = catalog(disabled, assignment("operator", A, ACTIVATE),
                assignment("operator", B, ACTIVATE), assignment("operator", WEB, EXECUTE));
        catalog.requireActivation("operator", A, KEY, "release-8");
        forbidden(() -> catalog.requireActivation("operator", B, KEY, "release-8"));
        forbidden(() -> catalog.requireExecution("operator", WEB, KEY, "release-8"));
        assertEquals(Reason.MAISON_NOT_ENABLED, disabled.resolve(WEB).reason());
        var ungranted = resolver(Map.of(A, READY_BOTH), Map.of(A, Setting.value("STANDARD")));
        assertEquals(Reason.NOT_GRANTED, ungranted.resolve(WEB).reason());
        forbidden(() -> ungranted.preview(WEB, Optional.of(Setting.value("STANDARD"))));
    }

    @Test
    void activationRequiresAnAuthorizedExactRevisionBeforeEvaluatingValues() {
        var inactive = new EffectiveConfigResolver(POLICY, "release-8", Map.of(A, READY_BOTH),
                Set.of(), Map.of(A, Setting.value("STANDARD")));
        var catalog = catalog(inactive, assignment("operator", A, ACTIVATE), assignment("viewer", A, VIEW));
        for (String stale : new String[]{null, "", "release-7", "RELEASE-8"}) {
            forbidden(() -> catalog.requireActivation("viewer", A, KEY, stale));
            assertEquals(DcErrorCode.CONFLICT, assertThrows(DcException.class,
                    () -> catalog.requireActivation("operator", A, KEY, stale)).getErrorCode());
        }
        catalog.requireActivation("operator", A, KEY, "release-8");
        assertEquals(Reason.MAISON_NOT_ENABLED, inactive.resolve(A).reason());
    }

    @Test
    void validUnsetAndDisabledValuesNeverBecomeExecutionPermission() {
        for (Map<ConfigScope, Setting> settings : List.of(Map.<ConfigScope, Setting>of(), Map.of(A, Setting.off()))) {
            var catalog = catalog(resolver(Map.of(A, READY_BOTH), settings),
                    assignment("operator", A, ACTIVATE), assignment("operator", A, EXECUTE));
            catalog.requireActivation("operator", A, KEY, "release-8");
            forbidden(() -> catalog.requireExecution("operator", A, KEY, "release-8"));
        }
    }

    @Test
    void activationChecksDormantMaisonSettingAgainstTheCurrentGroupGrant() {
        var limited = new Grant(READY, Set.of("STANDARD"));
        var inactive = new EffectiveConfigResolver(POLICY, "release-8", Map.of(A, limited, B, READY_BOTH),
                Set.of(), Map.of(A, Setting.value("ASSISTED"), B, Setting.value("ASSISTED")));
        var catalog = catalog(inactive, assignment("operator", A, ACTIVATE), assignment("operator", B, ACTIVATE));
        assertEquals(Reason.MAISON_NOT_ENABLED, inactive.resolve(A).reason());
        forbidden(() -> catalog.requireActivation("operator", A, KEY, "release-8"));
        catalog.requireActivation("operator", B, KEY, "release-8");
        assertEquals(Reason.MAISON_NOT_ENABLED, inactive.resolve(B).reason());
    }

    @Test
    void activationRejectsAnInheritedDefaultOutsideTheGrantAndIllegalLocalOverrides() {
        var technical = new ConfigDefinition(KEY, Owner.GROUP_TECHNICAL, Type.CHOICE, Risk.STANDARD,
                Set.of(CHANNEL), VALUES, "STANDARD", false);
        var inherited = new EffectiveConfigResolver(technical, "release-8",
                Map.of(A, new Grant(READY, Set.of("ASSISTED"))), Set.of(), Map.of());
        var illegal = new EffectiveConfigResolver(technical, "release-8", Map.of(A, READY_BOTH),
                Set.of(), Map.of(A, Setting.value("ASSISTED")));
        for (var resolver : List.of(inherited, illegal)) {
            var catalog = catalog(resolver, assignment("operator", A, ACTIVATE));
            forbidden(() -> catalog.requireActivation("operator", A, KEY, "release-8"));
        }
    }

    @Test
    void malformedUnicodeCannotAliasAChannelStoreSubjectOrReleaseDuringEncoding() {
        for (String invalid : List.of("A\uD800", "B\uDC00")) {
            assertThrows(IllegalArgumentException.class, () -> channel(A, invalid));
            assertThrows(IllegalArgumentException.class, () -> new ConfigScope("tenant", "A", "WEB", invalid, null));
            assertThrows(IllegalArgumentException.class, () -> new ConfigScope("tenant", "A", null, null, invalid));
            assertThrows(IllegalArgumentException.class, () -> assignment(invalid, A, ACTIVATE));
            assertThrows(IllegalArgumentException.class, () -> new ConfigurationCatalog(invalid, List.of(), Set.of()));
            assertThrows(IllegalArgumentException.class, () -> Setting.value(invalid));
        }
    }

    @Test
    void malformedCallerIsDeniedWithoutRevealingWhetherAKeyExists() {
        var catalog = catalog(resolver(Map.of(A, READY_BOTH), Map.of()), assignment("operator", A, VIEW));
        for (String key : List.of(KEY, "unknown")) {
            forbidden(() -> catalog.matrix("operator*", List.of(A), List.of(key)));
        }
    }

    @Test
    void groupDefaultIsOverridableOnlyWithinEveryAncestorsResourceGrant() {
        var definition = new ConfigDefinition(KEY, Owner.GROUP_TECHNICAL, Type.CHOICE, Risk.STANDARD,
                Set.of(CHANNEL), VALUES, "STANDARD", false);
        var resolver = new EffectiveConfigResolver(definition, "release-8", Map.of(A, READY_BOTH, WEB, READY_BOTH),
                Set.of(A), Map.of());
        assertEquals(Reason.GROUP_DEFAULT, resolver.resolve(WEB).reason());
        assertEquals("ASSISTED", resolver.preview(WEB, Optional.of(Setting.value("ASSISTED"))).value());
        assertEquals("STANDARD", resolver.resolve(WEB).value());
        forbidden(() -> resolver.preview(A, Optional.of(Setting.value("ASSISTED"))));
        var limited = new EffectiveConfigResolver(definition, "release-8",
                Map.of(A, new Grant(READY, Set.of("STANDARD")), WEB, READY_BOTH), Set.of(A), Map.of());
        forbidden(() -> limited.preview(WEB, Optional.of(Setting.value("ASSISTED"))));
        forbidden(() -> limited.preview(WEB, Optional.of(Setting.value("UNKNOWN"))));
    }

    @Test
    void removingAChannelOverrideRestoresTheDisabledTechnicalDefaultWithoutMutatingLive() {
        var domain = Set.of("true", "false");
        var grant = new Grant(READY, domain);
        var technical = new ConfigDefinition(KEY, Owner.GROUP_TECHNICAL, Type.BOOLEAN, Risk.HIGH,
                Set.of(CHANNEL), domain, "false", false);
        var resolver = new EffectiveConfigResolver(technical, "release-8", Map.of(A, grant, WEB, grant),
                Set.of(A), Map.of(WEB, Setting.value("true")));
        var catalog = catalog(resolver, assignment("editor", WEB, CONFIGURE), assignment("sale", WEB, EXECUTE));
        var preview = catalog.validateDraft("editor", WEB, KEY, "release-8", Optional.empty());
        assertEquals(State.DISABLED, preview.state());
        assertEquals(Reason.SWITCHED_OFF, preview.reason());
        assertEquals("false", preview.value());
        assertFalse(preview.enabled());
        assertNull(preview.source());
        assertEquals("true", catalog.requireExecution("sale", WEB, KEY, "release-8").value());
    }

    @Test
    void invalidCatalogMetadataCannotGrantNewValuesOrMoveActivationToAChannel() {
        assertThrows(IllegalArgumentException.class, () -> resolver(
                Map.of(A, new Grant(READY, Set.of("UNKNOWN"))), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new EffectiveConfigResolver(POLICY, "release-8",
                Map.of(A, READY_BOTH, WEB, READY_BOTH), Set.of(WEB), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new ConfigDefinition(KEY, Owner.GROUP_TECHNICAL,
                Type.BOOLEAN, Risk.HIGH, Set.of(), Set.of("TRUE", "false"), "false", false));
        assertThrows(IllegalArgumentException.class, () -> new ConfigDefinition(KEY, Owner.GROUP_TECHNICAL,
                Type.CHOICE, Risk.HIGH, Set.of(MAISON), VALUES, "STANDARD", true));
        assertThrows(IllegalArgumentException.class, () -> new ConfigDefinition(KEY, Owner.EXTERNAL,
                Type.CHOICE, Risk.HIGH, Set.of(STORE), VALUES, null, false));
    }

    @Test
    void groupHardConstraintAndExternalMasterAreReadOnlyEvenForAnAssignedEditor() {
        var locked = new ConfigDefinition(KEY, Owner.GROUP_TECHNICAL, Type.CHOICE, Risk.HIGH,
                Set.of(), VALUES, "STANDARD", true);
        var group = new EffectiveConfigResolver(locked, "release-8", Map.of(A, READY_BOTH), Set.of(A), Map.of());
        assertEquals(State.LOCKED, group.resolve(A).state());
        var external = new ConfigDefinition(KEY, Owner.EXTERNAL, Type.CHOICE, Risk.HIGH, Set.of(), VALUES, null, false);
        var master = new EffectiveConfigResolver(external, "release-8", Map.of(A, READY_BOTH), Set.of(A),
                Map.of(A, Setting.value("ASSISTED")));
        assertEquals(State.READ_ONLY, master.resolve(A).state());
        for (var value : List.of(group, master)) {
            var catalog = catalog(value, assignment("editor", A, CONFIGURE));
            forbidden(() -> catalog.validateDraft("editor", A, KEY, "release-8", Optional.of(Setting.off())));
            forbidden(() -> catalog.validateDraft("editor", A, KEY, "release-8", Optional.empty()));
        }
        var corrupt = new EffectiveConfigResolver(locked, "release-8", Map.of(A, READY_BOTH), Set.of(A),
                Map.of(A, Setting.value("ASSISTED")));
        assertEquals(State.RESTRICTED, corrupt.resolve(A).state());
        assertFalse(corrupt.resolve(A).enabled());
    }

    @Test
    void instanceAndStoreWithTheSameIdentifierHaveDifferentParents() {
        var instance = new ConfigScope("tenant", "A", "WEB", "001", null);
        var store = new ConfigScope("tenant", "A", null, null, "001");
        var resolver = resolver(Map.of(A, READY_BOTH, WEB, READY_BOTH, instance, READY_BOTH, store, READY_BOTH),
                Map.of(A, Setting.value("STANDARD"), WEB, Setting.off()));
        assertEquals(State.DISABLED, resolver.resolve(instance).state());
        assertEquals(WEB, resolver.resolve(instance).source());
        assertEquals("STANDARD", resolver.resolve(store).value());
        forbidden(() -> resolver.preview(instance, Optional.of(Setting.value("ASSISTED"))));
        assertThrows(IllegalArgumentException.class, () -> new ConfigScope("tenant", "A", "WEB", "001", "001"));
    }

    @Test
    void staleRevisionsAndDuplicateDefinitionsCannotMixWithLiveExecution() {
        var mutable = new HashMap<ConfigScope, Setting>();
        mutable.put(A, Setting.value("STANDARD"));
        var resolver = resolver(Map.of(A, READY_BOTH, WEB, READY_BOTH), mutable);
        mutable.clear();
        var catalog = catalog(resolver, assignment("caller", WEB, EXECUTE), assignment("editor", WEB, CONFIGURE));
        assertEquals("STANDARD", catalog.requireExecution("caller", WEB, KEY, "release-8").value());
        assertEquals(DcErrorCode.CONFLICT, assertThrows(DcException.class,
                () -> catalog.requireExecution("caller", WEB, KEY, "release-7")).getErrorCode());
        assertEquals(DcErrorCode.CONFLICT, assertThrows(DcException.class,
                () -> catalog.validateDraft("editor", WEB, KEY, "release-7", Optional.empty())).getErrorCode());
        assertThrows(IllegalArgumentException.class, () -> new ConfigurationCatalog("release-7", List.of(resolver), Set.of()));
        assertThrows(IllegalArgumentException.class, () -> catalogWithDuplicates(resolver));
    }

    private void catalogWithDuplicates(EffectiveConfigResolver resolver) {
        new ConfigurationCatalog("release-8", List.of(resolver, resolver), Set.of());
    }

    @Test
    void businessDefaultsCannotBeSetByGroupAndBooleanOffCannotBeReopenedByChild() {
        assertThrows(IllegalArgumentException.class, () -> new ConfigDefinition(KEY, Owner.MAISON_BUSINESS,
                Type.CHOICE, Risk.HIGH, Set.of(MAISON), VALUES, "STANDARD", false));
        var definition = new ConfigDefinition(KEY, Owner.MAISON_BUSINESS, Type.BOOLEAN, Risk.HIGH,
                Set.of(MAISON, CHANNEL), Set.of("true", "false"), null, false);
        var grant = new Grant(READY, Set.of("true", "false"));
        var resolver = new EffectiveConfigResolver(definition, "release-8", Map.of(A, grant, WEB, grant),
                Set.of(A), Map.of(A, Setting.value("false"), WEB, Setting.value("true")));
        assertFalse(resolver.resolve(WEB).enabled());
        forbidden(() -> resolver.preview(WEB, Optional.of(Setting.value("true"))));
        assertThrows(IllegalArgumentException.class, () -> new ConfigScope("tenant", "*", null, null, null));
    }
}
