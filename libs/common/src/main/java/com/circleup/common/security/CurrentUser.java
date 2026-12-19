package com.circleup.common.security;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable representation of the authenticated caller identity forwarded by APISIX
 * via {@code X-User-Id}, {@code X-User-Role}, {@code X-User-Region}, and optional {@code X-User-Org}
 * headers (matching JWT claims {@code sub}, {@code role}, {@code region}, {@code orgId}).
 *
 * <p>Blank {@code orgId} values are normalized to {@code null} so rule resolution
 * ({@code ORG -> REGION -> GLOBAL}) reliably distinguishes an absent organization from a populated one.
 */
public record CurrentUser(
        UUID userId,
        String role,
        String region,
        String orgId
) {

    public CurrentUser {
        Objects.requireNonNull(userId, "userId must not be null");
        if (role == null || role.isBlank()) {
            throw new IllegalArgumentException("role must not be blank");
        }
        if (region == null || region.isBlank()) {
            throw new IllegalArgumentException("region must not be blank");
        }
        role = role.trim();
        region = region.trim();
        orgId = (orgId == null || orgId.isBlank()) ? null : orgId.trim();
    }

    /**
     * Convenience constructor when the caller does not belong to an organization.
     */
    public CurrentUser(UUID userId, String role, String region) {
        this(userId, role, region, null);
    }

    /**
     * Returns {@code orgId} as an {@link Optional}, empty when the user has no organization.
     */
    public Optional<String> orgIdOptional() {
        return Optional.ofNullable(orgId);
    }

    /**
     * Returns {@code true} when {@code orgId} is present (non-null and non-blank).
     */
    public boolean hasOrg() {
        return orgId != null;
    }

    /**
     * Checks whether the user holds the given role name (case-insensitive).
     */
    public boolean hasRole(String expectedRole) {
        return expectedRole != null && !expectedRole.isBlank() && role.equalsIgnoreCase(expectedRole.trim());
    }

    /**
     * Returns {@code true} if the user has the {@code ADMIN} role required for {@code /admin/**}.
     */
    public boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(role);
    }
}

