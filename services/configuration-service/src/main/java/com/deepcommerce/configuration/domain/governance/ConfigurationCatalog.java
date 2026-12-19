package com.deepcommerce.configuration.domain.governance;

import com.deepcommerce.configuration.domain.governance.EffectiveConfigResolver.Effective;
import com.deepcommerce.configuration.domain.governance.EffectiveConfigResolver.Setting;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;

import java.util.*;

/** Immutable release selected on the server. Authorizations come from verified assignments, never the wire. */
public final class ConfigurationCatalog {
    public enum Action { VIEW, CONFIGURE, ACTIVATE, EXECUTE, EXCEPTION }

    public record Assignment(String subject, ConfigScope scope, String key, Action action) {
        public Assignment {
            ConfigScope.exact(subject);
            Objects.requireNonNull(scope);
            ConfigScope.exact(key);
            Objects.requireNonNull(action);
        }
    }

    public record Cell(Effective effective, ConfigDefinition.Owner owner, ConfigDefinition.Risk risk) {}

    private final String release;
    private final Map<String, EffectiveConfigResolver> definitions;
    private final Set<Assignment> assignments;

    public ConfigurationCatalog(String release, Collection<EffectiveConfigResolver> resolvers,
                                Set<Assignment> assignments) {
        ConfigScope.exact(release);
        this.release = release;
        this.assignments = Set.copyOf(assignments);
        var index = new HashMap<String, EffectiveConfigResolver>();
        for (var resolver : resolvers) {
            if (!release.equals(resolver.release()) || index.putIfAbsent(resolver.definition().key(), resolver) != null) {
                throw new IllegalArgumentException("Mixed release or duplicate configuration definition");
            }
        }
        definitions = Map.copyOf(index);
    }

    /** No partial response for a request containing another workspace. Order follows the requested axes. */
    public List<Cell> matrix(String subject, List<ConfigScope> scopes, List<String> keys) {
        var result = new ArrayList<Cell>();
        for (var scope : scopes) {
            for (var key : keys) {
                var resolver = authorized(subject, scope, key, Action.VIEW);
                var definition = resolver.definition();
                result.add(new Cell(resolver.resolve(scope), definition.owner(), definition.risk()));
            }
        }
        return List.copyOf(result);
    }

    public Effective validateDraft(String subject, ConfigScope scope, String key, String expectedRelease,
                                   Optional<Setting> change) {
        var resolver = authorized(subject, scope, key, Action.CONFIGURE);
        if (!release.equals(expectedRelease)) throw new DcException(DcErrorCode.CONFLICT);
        return resolver.preview(scope, change);
    }

    public void requireActivation(String subject, ConfigScope maison, String key, String expectedRelease) {
        var resolver = authorized(subject, maison, key, Action.ACTIVATE);
        if (!release.equals(expectedRelease)) throw new DcException(DcErrorCode.CONFLICT);
        resolver.requireActivationAllowed(maison);
    }

    public Effective requireExecution(String subject, ConfigScope scope, String key, String pinnedRelease) {
        var resolver = authorized(subject, scope, key, Action.EXECUTE);
        if (!release.equals(pinnedRelease)) throw new DcException(DcErrorCode.CONFLICT);
        var effective = resolver.resolve(scope);
        if (!effective.enabled()) throw new DcException(DcErrorCode.FORBIDDEN);
        return effective;
    }

    private EffectiveConfigResolver authorized(String subject, ConfigScope target, String key, Action action) {
        if (!ConfigScope.isExact(subject) || target == null || !ConfigScope.isExact(key)
                || !definitions.containsKey(key)
                || !assignments.contains(new Assignment(subject, target, key, action))) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        return definitions.get(key);
    }
}
