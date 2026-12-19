package com.circleup.common.rules;

import java.util.Objects;

/**
 * Immutable set of CircleUp platform rules or partial scope overrides.
 *
 * <p>Fields may be {@code null} when representing partial overrides at a scope level such as
 * {@link RuleScope#REGION} or {@link RuleScope#ORG}; {@code null} fields inherit their effective
 * value from lower-precedence scopes down to {@link #DEFAULT}.
 *
 * @param minGroupSize minimum members allowed in a group
 * @param maxGroupSize maximum members allowed in a group
 * @param minAge       minimum user age in years
 * @param maxAge       maximum user age in years
 * @param maxImageMb   maximum uploaded image size in megabytes
 * @param maxCallUsers maximum concurrent participants allowed in a call
 */
public record RuleSet(
        Integer minGroupSize,
        Integer maxGroupSize,
        Integer minAge,
        Integer maxAge,
        Integer maxImageMb,
        Integer maxCallUsers
) {

    /**
     * In-memory platform defaults used when no explicit global, region, or org value is provided.
     */
    public static final RuleSet DEFAULT = new RuleSet(2, 50, 13, 120, 10, 8);

    public RuleSet {
        requirePositiveIfPresent("minGroupSize", minGroupSize);
        requirePositiveIfPresent("maxGroupSize", maxGroupSize);
        requirePositiveIfPresent("minAge", minAge);
        requirePositiveIfPresent("maxAge", maxAge);
        requirePositiveIfPresent("maxImageMb", maxImageMb);
        requirePositiveIfPresent("maxCallUsers", maxCallUsers);
        if (minGroupSize != null && maxGroupSize != null && minGroupSize > maxGroupSize) {
            throw new IllegalArgumentException(
                    "minGroupSize (" + minGroupSize + ") must be <= maxGroupSize (" + maxGroupSize + ")");
        }
        if (minAge != null && maxAge != null && minAge > maxAge) {
            throw new IllegalArgumentException(
                    "minAge (" + minAge + ") must be <= maxAge (" + maxAge + ")");
        }
    }

    /**
     * Returns an empty partial {@link RuleSet} with all fields {@code null}.
     *
     * @return empty {@link RuleSet}
     */
    public static RuleSet empty() {
        return new RuleSet(null, null, null, null, null, null);
    }

    /**
     * Creates a new fluent builder for {@link RuleSet}.
     *
     * @return new {@link Builder}
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Merges this {@link RuleSet} over a lower-precedence fallback {@link RuleSet}.
     * Every non-null field on {@code this} overrides the corresponding field on {@code fallback}.
     *
     * @param fallback lower-precedence rules (must not be {@code null})
     * @return merged {@link RuleSet}
     */
    public RuleSet mergeWithFallback(RuleSet fallback) {
        Objects.requireNonNull(fallback, "fallback must not be null");
        return new RuleSet(
                minGroupSize != null ? minGroupSize : fallback.minGroupSize,
                maxGroupSize != null ? maxGroupSize : fallback.maxGroupSize,
                minAge != null ? minAge : fallback.minAge,
                maxAge != null ? maxAge : fallback.maxAge,
                maxImageMb != null ? maxImageMb : fallback.maxImageMb,
                maxCallUsers != null ? maxCallUsers : fallback.maxCallUsers
        );
    }

    private static void requirePositiveIfPresent(String fieldName, Integer value) {
        if (value != null && value <= 0) {
            throw new IllegalArgumentException(fieldName + " must be positive, got: " + value);
        }
    }

    /**
     * Fluent builder for constructing complete or partial {@link RuleSet} instances.
     */
    public static final class Builder {
        private Integer minGroupSize;
        private Integer maxGroupSize;
        private Integer minAge;
        private Integer maxAge;
        private Integer maxImageMb;
        private Integer maxCallUsers;

        private Builder() {
        }

        public Builder minGroupSize(Integer minGroupSize) {
            this.minGroupSize = minGroupSize;
            return this;
        }

        public Builder maxGroupSize(Integer maxGroupSize) {
            this.maxGroupSize = maxGroupSize;
            return this;
        }

        public Builder minAge(Integer minAge) {
            this.minAge = minAge;
            return this;
        }

        public Builder maxAge(Integer maxAge) {
            this.maxAge = maxAge;
            return this;
        }

        public Builder maxImageMb(Integer maxImageMb) {
            this.maxImageMb = maxImageMb;
            return this;
        }

        public Builder maxCallUsers(Integer maxCallUsers) {
            this.maxCallUsers = maxCallUsers;
            return this;
        }

        public RuleSet build() {
            return new RuleSet(minGroupSize, maxGroupSize, minAge, maxAge, maxImageMb, maxCallUsers);
        }
    }
}
