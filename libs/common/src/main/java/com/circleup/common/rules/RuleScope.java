package com.circleup.common.rules;

/**
 * Scope levels in the CircleUp rule hierarchy.
 *
 * <p>Precedence order from highest to lowest is {@code ORG > REGION > GLOBAL}.
 */
public enum RuleScope {
    /** Organization-specific overrides (highest precedence). */
    ORG,
    /** Regional overrides (overrides {@link #GLOBAL}, overridden by {@link #ORG}). */
    REGION,
    /** Platform-wide global rules (lowest precedence). */
    GLOBAL
}
