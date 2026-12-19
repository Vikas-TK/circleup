package com.circleup.common.rules;

/**
 * Target context used to resolve effective rules across the {@code org > region > global} hierarchy.
 *
 * <p>Blank or whitespace-only identifiers are normalized to {@code null}.
 *
 * @param orgId      optional organization identifier
 * @param regionCode optional region code (e.g. {@code "EU"}, {@code "IN"}, {@code "US"})
 */
public record RuleContext(String orgId, String regionCode) {

    public RuleContext {
        orgId = normalize(orgId);
        regionCode = normalize(regionCode);
    }

    /**
     * Returns a context representing global-only resolution (no org or region overrides).
     *
     * @return global {@link RuleContext}
     */
    public static RuleContext global() {
        return new RuleContext(null, null);
    }

    /**
     * Returns a context scoped to a region without an organization override.
     *
     * @param regionCode region code
     * @return region {@link RuleContext}
     */
    public static RuleContext forRegion(String regionCode) {
        return new RuleContext(null, regionCode);
    }

    /**
     * Returns a context scoped to an organization without a region override.
     *
     * @param orgId organization identifier
     * @return organization {@link RuleContext}
     */
    public static RuleContext forOrg(String orgId) {
        return new RuleContext(orgId, null);
    }

    /**
     * Returns a context with both organization and region identifiers.
     *
     * @param orgId      organization identifier (nullable)
     * @param regionCode region code (nullable)
     * @return {@link RuleContext}
     */
    public static RuleContext of(String orgId, String regionCode) {
        return new RuleContext(orgId, regionCode);
    }

    /**
     * Whether an organization identifier is present.
     *
     * @return {@code true} if {@link #orgId()} is non-null
     */
    public boolean hasOrg() {
        return orgId != null;
    }

    /**
     * Whether a region code is present.
     *
     * @return {@code true} if {@link #regionCode()} is non-null
     */
    public boolean hasRegion() {
        return regionCode != null;
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
