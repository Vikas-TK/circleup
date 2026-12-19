package com.circleup.common.security;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurrentUserTest {

    @Test
    void constructsValidUserWithOrg() {
        UUID id = UUID.fromString("11111111-2222-3333-4444-555555555555");
        CurrentUser user = new CurrentUser(id, " ADMIN ", " in-south ", " org-42 ");

        assertThat(user.userId()).isEqualTo(id);
        assertThat(user.role()).isEqualTo("ADMIN");
        assertThat(user.region()).isEqualTo("in-south");
        assertThat(user.orgId()).isEqualTo("org-42");
        assertThat(user.hasOrg()).isTrue();
        assertThat(user.orgIdOptional()).contains("org-42");
        assertThat(user.isAdmin()).isTrue();
        assertThat(user.hasRole("admin")).isTrue();
    }

    @Test
    void normalizesAbsentAndBlankOrgIdToNull() {
        UUID id = UUID.randomUUID();
        CurrentUser noOrg = new CurrentUser(id, "USER", "eu-west");
        CurrentUser blankOrg = new CurrentUser(id, "USER", "eu-west", "   ");

        assertThat(noOrg.orgId()).isNull();
        assertThat(noOrg.hasOrg()).isFalse();
        assertThat(noOrg.orgIdOptional()).isEmpty();
        assertThat(noOrg.isAdmin()).isFalse();

        assertThat(blankOrg.orgId()).isNull();
        assertThat(blankOrg.hasOrg()).isFalse();
        assertThat(blankOrg.orgIdOptional()).isEmpty();
        assertThat(blankOrg).isEqualTo(noOrg);
    }

    @Test
    void supportsArbitraryRoleNamesWithoutUnagreedRestrictions() {
        CurrentUser user = new CurrentUser(UUID.randomUUID(), "MODERATOR", "us-east", null);
        assertThat(user.role()).isEqualTo("MODERATOR");
        assertThat(user.hasRole("moderator")).isTrue();
        assertThat(user.isAdmin()).isFalse();
        assertThat(user.hasRole(" ")).isFalse();
    }

    @Test
    void rejectsNullUserIdAndBlankRequiredFields() {
        UUID id = UUID.randomUUID();
        assertThatNullPointerException()
                .isThrownBy(() -> new CurrentUser(null, "USER", "in-south", null));
        assertThatThrownBy(() -> new CurrentUser(id, " ", "in-south", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CurrentUser(id, "USER", null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
