package com.deepcommerce.configuration.domain.governance;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;

import java.util.*;

import static com.deepcommerce.configuration.domain.governance.ConfigDefinition.*;

/**
 * Evaluates one immutable catalog revision. Callers supply a server-selected scope and snapshot,
 * not a user-submitted catalog. A resource grant alone never enables a Maison or a transaction.
 */
public final class EffectiveConfigResolver {
    public enum State { UNSET, INHERITED, LOCKED, OVERRIDDEN, DISABLED, READ_ONLY, RESTRICTED, UNAVAILABLE, UNSUPPORTED }
    public enum Availability { READY, TEMPORARILY_UNAVAILABLE, UNSUPPORTED }
    public enum Reason { NOT_CONFIGURED, GROUP_DEFAULT, GROUP_LOCK, PARENT, LOCAL, SWITCHED_OFF,
        EXTERNAL_MASTER, NOT_GRANTED, MAISON_NOT_ENABLED, PLATFORM_UNAVAILABLE, NOT_SUPPORTED, INVALID_OVERRIDE }

    /** An omitted map entry inherits. Explicit disable shadows all parent values. */
    public record Setting(String value, boolean disabled) {
        public Setting {
            if (disabled != (value == null)) throw new IllegalArgumentException("Use a value or disable");
            if (value != null) ConfigScope.exact(value);
        }
        public static Setting value(String value) { return new Setting(Objects.requireNonNull(value), false); }
        public static Setting off() { return new Setting(null, true); }
    }

    /** Server-side assignment of the resource and the permissible subset of the catalog domain. */
    public record Grant(Availability availability, Set<String> values) {
        public Grant {
            Objects.requireNonNull(availability);
            values = Set.copyOf(values);
            if (values.isEmpty()) throw new IllegalArgumentException("Empty resource grant");
        }
    }

    public record Effective(String key, String release, ConfigScope target, ConfigScope source, State state,
                            Reason reason, String value, boolean enabled) {}

    private final ConfigDefinition definition;
    private final String release;
    private final Map<ConfigScope, Grant> grants;
    private final Set<ConfigScope> enabledMaisons;
    private final Map<ConfigScope, Setting> settings;

    public EffectiveConfigResolver(ConfigDefinition definition, String release, Map<ConfigScope, Grant> grants,
                                   Set<ConfigScope> enabledMaisons, Map<ConfigScope, Setting> settings) {
        this.definition = Objects.requireNonNull(definition);
        ConfigScope.exact(release);
        this.release = release;
        this.grants = Map.copyOf(grants);
        this.enabledMaisons = Set.copyOf(enabledMaisons);
        this.settings = Map.copyOf(settings);
        for (var entry : this.grants.entrySet()) {
            if (!definition.allowedValues().containsAll(entry.getValue().values())) {
                throw new IllegalArgumentException("Grant exceeds definition");
            }
        }
        if (this.enabledMaisons.stream().anyMatch(s -> s.level() != ConfigScope.Level.MAISON)) {
            throw new IllegalArgumentException("Activation belongs to the Maison");
        }
    }

    public ConfigDefinition definition() { return definition; }
    public String release() { return release; }

    public Effective resolve(ConfigScope target) {
        var path = ancestors(target);
        for (var scope : path) {
            var grant = grants.get(scope);
            if (grant == null) return denied(target, State.RESTRICTED, Reason.NOT_GRANTED);
            if (grant.availability() == Availability.UNSUPPORTED) {
                return denied(target, State.UNSUPPORTED, Reason.NOT_SUPPORTED);
            }
            if (grant.availability() != Availability.READY) {
                return denied(target, State.UNAVAILABLE, Reason.PLATFORM_UNAVAILABLE);
            }
        }
        if (!enabledMaisons.contains(path.get(0))) {
            return denied(target, State.RESTRICTED, Reason.MAISON_NOT_ENABLED);
        }
        return resolveGranted(target, path);
    }

    private Effective resolveGranted(ConfigScope target, List<ConfigScope> path) {
        String value = definition.groupDefault();
        ConfigScope source = null;
        for (var scope : path) {
            var setting = settings.get(scope);
            if (setting == null) continue;
            if (definition.locked() || (definition.owner() != Owner.EXTERNAL && !definition.overrides().contains(scope.level()))) {
                return denied(target, State.RESTRICTED, Reason.INVALID_OVERRIDE);
            }
            if (setting.disabled()) {
                return new Effective(definition.key(), release, target, scope, State.DISABLED, Reason.SWITCHED_OFF, null, false);
            }
            if (!permitted(scope, setting.value())) return denied(target, State.RESTRICTED, Reason.INVALID_OVERRIDE);
            if (definition.type() == Type.BOOLEAN && "false".equals(setting.value())) {
                return new Effective(definition.key(), release, target, scope, State.DISABLED, Reason.SWITCHED_OFF, "false", false);
            }
            value = setting.value();
            source = scope;
        }
        if (value == null) return denied(target, State.UNSET, Reason.NOT_CONFIGURED);
        if (!permitted(target, value)) return denied(target, State.RESTRICTED, Reason.INVALID_OVERRIDE);
        boolean enabled = definition.type() != Type.BOOLEAN || Boolean.parseBoolean(value);
        State state;
        Reason reason;
        if (definition.owner() == Owner.EXTERNAL) {
            state = State.READ_ONLY;
            reason = Reason.EXTERNAL_MASTER;
        } else if (definition.locked()) {
            state = State.LOCKED;
            reason = Reason.GROUP_LOCK;
        } else if (!enabled) {
            state = State.DISABLED;
            reason = Reason.SWITCHED_OFF;
        } else if (target.equals(source)) {
            state = State.OVERRIDDEN;
            reason = Reason.LOCAL;
        } else {
            state = State.INHERITED;
            reason = source == null ? Reason.GROUP_DEFAULT : Reason.PARENT;
        }
        return new Effective(definition.key(), release, target, source, state, reason, value, enabled);
    }

    /** Validate the proposed delta without mutating the live release. Empty removes a local override. */
    public Effective preview(ConfigScope target, Optional<Setting> change) {
        if (definition.owner() == Owner.EXTERNAL || definition.locked()
                || !definition.overrides().contains(target.level())) throw forbidden();
        var proposed = new HashMap<>(settings);
        if (change.isPresent()) proposed.put(target, change.get());
        else proposed.remove(target);
        var result = new EffectiveConfigResolver(definition, release, grants, enabledMaisons, proposed).resolve(target);
        if (result.state() == State.RESTRICTED || result.state() == State.UNAVAILABLE
                || result.state() == State.UNSUPPORTED || (change.isPresent() && !target.equals(result.source()))) {
            throw forbidden();
        }
        return result;
    }

    /** Activation changes are separate from value overrides and require an explicit Group resource grant. */
    void requireActivationAllowed(ConfigScope maison) {
        var grant = grants.get(maison);
        if (maison.level() != ConfigScope.Level.MAISON || grant == null || grant.availability() != Availability.READY
                || definition.owner() == Owner.EXTERNAL || definition.locked()) throw forbidden();
        // The live switch is still off. Check the value that would become visible without flipping it.
        if (resolveGranted(maison, List.of(maison)).reason() == Reason.INVALID_OVERRIDE) throw forbidden();
    }

    private boolean permitted(ConfigScope scope, String value) {
        return ancestors(scope).stream().allMatch(s -> grants.get(s).values().contains(value));
    }

    private static List<ConfigScope> ancestors(ConfigScope target) {
        var path = new ArrayList<ConfigScope>();
        for (var s = Objects.requireNonNull(target); s != null; s = s.parent()) path.add(s);
        Collections.reverse(path);
        return path;
    }

    private Effective denied(ConfigScope target, State state, Reason reason) {
        return new Effective(definition.key(), release, target, null, state, reason, null, false);
    }

    private static DcException forbidden() { return new DcException(DcErrorCode.FORBIDDEN); }
}
