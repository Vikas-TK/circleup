package com.circleup.common.rules;

import java.util.Optional;

/**
 * Provider abstraction for loading rule overrides at a specific {@link RuleScope}.
 */
@FunctionalInterface
public interface RuleSource {

    /**
     * Loads the configured rules for the given scope and optional scope identifier.
     *
     * @param scope   rule scope ({@link RuleScope#GLOBAL}, {@link RuleScope#REGION}, or {@link RuleScope#ORG})
     * @param scopeId scope identifier ({@code null} for {@link RuleScope#GLOBAL}, region code for
     *                {@link RuleScope#REGION}, or organization ID for {@link RuleScope#ORG})
     * @return configured {@link RuleSet}, or {@link Optional#empty()} if none is defined
     */
    Optional<RuleSet> findByScope(RuleScope scope, String scopeId);
}
