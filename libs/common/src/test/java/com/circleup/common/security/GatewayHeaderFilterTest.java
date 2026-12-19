package com.circleup.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayHeaderFilterTest {

    private static final AuthenticationEntryPoint STATUS_401_ENTRY_POINT =
            (request, response, authException) -> response.sendError(HttpServletResponse.SC_UNAUTHORIZED, authException.getMessage());

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void failClosedDefaultRejectsRequestsCarryingIdentityHeaders() throws Exception {
        GatewayHeaderFilter filter = new GatewayHeaderFilter(STATUS_401_ENTRY_POINT);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/admin/users");
        request.addHeader(GatewayHeaderFilter.HEADER_USER_ID, UUID.randomUUID().toString());
        request.addHeader(GatewayHeaderFilter.HEADER_USER_ROLE, "ADMIN");
        request.addHeader(GatewayHeaderFilter.HEADER_USER_REGION, "in-south");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicBoolean chainCalled = new AtomicBoolean(false);
        FilterChain chain = (req, res) -> chainCalled.set(true);

        filter.doFilter(request, response, chain);

        assertThat(chainCalled.get()).isFalse();
        assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void failClosedDefaultAllowsRequestsWithoutIdentityHeadersToProceedAnonymously() throws Exception {
        GatewayHeaderFilter filter = new GatewayHeaderFilter(STATUS_401_ENTRY_POINT);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicBoolean chainCalled = new AtomicBoolean(false);
        AtomicReference<Authentication> seenAuth = new AtomicReference<>();
        FilterChain chain = (req, res) -> {
            chainCalled.set(true);
            seenAuth.set(SecurityContextHolder.getContext().getAuthentication());
        };

        filter.doFilter(request, response, chain);

        assertThat(chainCalled.get()).isTrue();
        assertThat(seenAuth.get()).isNull();
    }

    @Test
    void populatesCurrentUserAndAuthorityWhenGatewayIsTrustedWithOrg() throws Exception {
        GatewayHeaderFilter filter = new GatewayHeaderFilter(req -> true, STATUS_401_ENTRY_POINT);
        UUID userId = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/groups");
        request.addHeader(GatewayHeaderFilter.HEADER_USER_ID, userId.toString());
        request.addHeader(GatewayHeaderFilter.HEADER_USER_ROLE, "user");
        request.addHeader(GatewayHeaderFilter.HEADER_USER_REGION, "ap-south");
        request.addHeader(GatewayHeaderFilter.HEADER_USER_ORG, "org-99");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<Authentication> seenAuth = new AtomicReference<>();
        FilterChain chain = (req, res) -> seenAuth.set(SecurityContextHolder.getContext().getAuthentication());

        filter.doFilter(request, response, chain);

        Authentication auth = seenAuth.get();
        assertThat(auth).isNotNull();
        assertThat(auth.isAuthenticated()).isTrue();
        assertThat(auth.getPrincipal()).isInstanceOf(CurrentUser.class);
        CurrentUser principal = (CurrentUser) auth.getPrincipal();
        assertThat(principal.userId()).isEqualTo(userId);
        assertThat(principal.role()).isEqualTo("user");
        assertThat(principal.region()).isEqualTo("ap-south");
        assertThat(principal.orgId()).isEqualTo("org-99");
        assertThat(auth.getAuthorities()).extracting("authority").containsExactly("ROLE_USER");
        // SecurityContextHolder is cleared after request completes
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void preservesAbsentOrgIdWhenHeaderMissingOrBlank() throws Exception {
        GatewayHeaderFilter filter = new GatewayHeaderFilter(req -> true, STATUS_401_ENTRY_POINT);
        UUID userId = UUID.randomUUID();

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/groups");
        request.addHeader(GatewayHeaderFilter.HEADER_USER_ID, userId.toString());
        request.addHeader(GatewayHeaderFilter.HEADER_USER_ROLE, "ADMIN");
        request.addHeader(GatewayHeaderFilter.HEADER_USER_REGION, "us-west");
        request.addHeader(GatewayHeaderFilter.HEADER_USER_ORG, "  ");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<CurrentUser> seenUser = new AtomicReference<>();
        FilterChain chain = (req, res) -> seenUser.set(
                (CurrentUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal()
        );

        filter.doFilter(request, response, chain);

        assertThat(seenUser.get().hasOrg()).isFalse();
        assertThat(seenUser.get().orgId()).isNull();
        assertThat(seenUser.get().isAdmin()).isTrue();
    }

    @Test
    void rejectsMalformedOrIncompleteIdentityHeadersWhenGatewayIsTrusted() throws Exception {
        GatewayHeaderFilter filter = new GatewayHeaderFilter(req -> true, STATUS_401_ENTRY_POINT);

        assertRejected(filter, requestWithHeaders("not-a-uuid", "USER", "in-south"));
        assertRejected(filter, requestWithHeaders(null, "ADMIN", "in-south"));
        assertRejected(filter, requestWithHeaders(UUID.randomUUID().toString(), "  ", "in-south"));
        assertRejected(filter, requestWithHeaders(UUID.randomUUID().toString(), "USER", null));

        MockHttpServletRequest orgOnly = new MockHttpServletRequest("GET", "/api/v1/test");
        orgOnly.addHeader(GatewayHeaderFilter.HEADER_USER_ORG, "org-1");
        assertRejected(filter, orgOnly);
    }

    @Test
    void rejectsDuplicateIdentityHeadersToPreventHeaderSmuggling() throws Exception {
        GatewayHeaderFilter filter = new GatewayHeaderFilter(req -> true, STATUS_401_ENTRY_POINT);
        MockHttpServletRequest req = (MockHttpServletRequest) requestWithHeaders(
                UUID.randomUUID().toString(),
                "USER",
                "in-south"
        );
        req.addHeader(GatewayHeaderFilter.HEADER_USER_ROLE, "ADMIN");
        assertRejected(filter, req);

        MockHttpServletRequest dupId = (MockHttpServletRequest) requestWithHeaders(
                UUID.randomUUID().toString(),
                "USER",
                "in-south"
        );
        dupId.addHeader(GatewayHeaderFilter.HEADER_USER_ID, UUID.randomUUID().toString());
        assertRejected(filter, dupId);
    }

    private static HttpServletRequest requestWithHeaders(String userId, String role, String region) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/test");
        if (userId != null) {
            req.addHeader(GatewayHeaderFilter.HEADER_USER_ID, userId);
        }
        if (role != null) {
            req.addHeader(GatewayHeaderFilter.HEADER_USER_ROLE, role);
        }
        if (region != null) {
            req.addHeader(GatewayHeaderFilter.HEADER_USER_REGION, region);
        }
        return req;
    }

    private static void assertRejected(GatewayHeaderFilter filter, HttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(chainCalled.get()).isFalse();
        assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}

