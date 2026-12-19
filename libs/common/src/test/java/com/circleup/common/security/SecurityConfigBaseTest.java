package com.circleup.common.security;

import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = SecurityConfigBaseTest.TestApplication.class)
class SecurityConfigBaseTest {

    private static final String TRUSTED_HEADER = "X-Test-Trusted";

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void permitsHealthAndServicePublicEndpointsWithoutAuth() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/public/ping"))
                .andExpect(status().isOk())
                .andExpect(content().string("pong"));
    }

    @Test
    void rejectsUnauthenticatedRequestsToProtectedEndpointsViaCustomEntryPoint() throws Exception {
        mockMvc.perform(get("/api/v1/protected/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Error-Handler", "entry-point"));
    }

    @Test
    void rejectsUntrustedGatewayHeadersEvenOnProtectedRoute() throws Exception {
        mockMvc.perform(get("/api/v1/protected/me")
                        .header(GatewayHeaderFilter.HEADER_USER_ID, UUID.randomUUID().toString())
                        .header(GatewayHeaderFilter.HEADER_USER_ROLE, "ADMIN")
                        .header(GatewayHeaderFilter.HEADER_USER_REGION, "in-south"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Error-Handler", "entry-point"));
    }

    @Test
    void allowsTrustedUserToAccessProtectedRouteButDeniesAdminRoutes() throws Exception {
        UUID userId = UUID.fromString("11111111-1111-1111-1111-111111111111");

        mockMvc.perform(get("/api/v1/protected/me")
                        .header(TRUSTED_HEADER, "true")
                        .header(GatewayHeaderFilter.HEADER_USER_ID, userId.toString())
                        .header(GatewayHeaderFilter.HEADER_USER_ROLE, "USER")
                        .header(GatewayHeaderFilter.HEADER_USER_REGION, "in-south"))
                .andExpect(status().isOk())
                .andExpect(content().string(userId + ":USER:in-south:none"));

        mockMvc.perform(get("/api/v1/admin/users")
                        .header(TRUSTED_HEADER, "true")
                        .header(GatewayHeaderFilter.HEADER_USER_ID, userId.toString())
                        .header(GatewayHeaderFilter.HEADER_USER_ROLE, "USER")
                        .header(GatewayHeaderFilter.HEADER_USER_REGION, "in-south"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("X-Error-Handler", "access-denied"));
    }

    @Test
    void allowsTrustedAdminToAccessAdminRoutesAndEnforcesRootAdminPath() throws Exception {
        UUID adminId = UUID.fromString("22222222-2222-2222-2222-222222222222");

        mockMvc.perform(get("/api/v1/admin/users")
                        .header(TRUSTED_HEADER, "true")
                        .header(GatewayHeaderFilter.HEADER_USER_ID, adminId.toString())
                        .header(GatewayHeaderFilter.HEADER_USER_ROLE, "ADMIN")
                        .header(GatewayHeaderFilter.HEADER_USER_REGION, "in-south")
                        .header(GatewayHeaderFilter.HEADER_USER_ORG, "org-1"))
                .andExpect(status().isOk())
                .andExpect(content().string("admin-ok"));

        mockMvc.perform(get("/admin/rules")
                        .header(TRUSTED_HEADER, "true")
                        .header(GatewayHeaderFilter.HEADER_USER_ID, adminId.toString())
                        .header(GatewayHeaderFilter.HEADER_USER_ROLE, "USER")
                        .header(GatewayHeaderFilter.HEADER_USER_REGION, "in-south"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/rules")
                        .header(TRUSTED_HEADER, "true")
                        .header(GatewayHeaderFilter.HEADER_USER_ID, adminId.toString())
                        .header(GatewayHeaderFilter.HEADER_USER_ROLE, "ADMIN")
                        .header(GatewayHeaderFilter.HEADER_USER_REGION, "in-south"))
                .andExpect(status().isOk())
                .andExpect(content().string("admin-rules-ok"));
    }

    @Test
    void enforcesCustomAuthorizationHook() throws Exception {
        UUID userId = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/special")
                        .header(TRUSTED_HEADER, "true")
                        .header(GatewayHeaderFilter.HEADER_USER_ID, userId.toString())
                        .header(GatewayHeaderFilter.HEADER_USER_ROLE, "USER")
                        .header(GatewayHeaderFilter.HEADER_USER_REGION, "in-south"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/special")
                        .header(TRUSTED_HEADER, "true")
                        .header(GatewayHeaderFilter.HEADER_USER_ID, userId.toString())
                        .header(GatewayHeaderFilter.HEADER_USER_ROLE, "SPECIAL")
                        .header(GatewayHeaderFilter.HEADER_USER_REGION, "in-south"))
                .andExpect(status().isOk())
                .andExpect(content().string("special-ok"));
    }

    @Test
    void rejectsWildcardPublicEndpointConfigurationDuringContextStartup() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(InvalidWildcardApplication.class)
                .web(WebApplicationType.SERVLET)
                .properties("server.port=0")
                .run()
                .close())
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({TestSecurityConfig.class, TestController.class})
    static class TestApplication {
    }

    @EnableWebSecurity
    static class TestSecurityConfig extends SecurityConfigBase {

        @Override
        protected String[] publicEndpoints() {
            return new String[]{"/api/v1/public/**"};
        }

        @Override
        protected void customizeAuthorization(
                AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry auth
        ) {
            auth.requestMatchers("/api/v1/special").hasRole("SPECIAL");
        }

        @Bean
        AuthenticationEntryPoint testAuthenticationEntryPoint() {
            return (request, response, authException) -> {
                response.setHeader("X-Error-Handler", "entry-point");
                response.sendError(HttpServletResponse.SC_UNAUTHORIZED, authException.getMessage());
            };
        }

        @Bean
        AccessDeniedHandler testAccessDeniedHandler() {
            return (request, response, accessDeniedException) -> {
                response.setHeader("X-Error-Handler", "access-denied");
                response.sendError(HttpServletResponse.SC_FORBIDDEN, accessDeniedException.getMessage());
            };
        }

        @Bean
        SecurityFilterChain testSecurityFilterChain(
                HttpSecurity http,
                AuthenticationEntryPoint entryPoint,
                AccessDeniedHandler accessDeniedHandler
        ) throws Exception {
            GatewayHeaderFilter filter = new GatewayHeaderFilter(
                    req -> "true".equals(req.getHeader(TRUSTED_HEADER)),
                    entryPoint
            );
            return buildSecurityFilterChain(http, filter, entryPoint, accessDeniedHandler);
        }
    }

    @RestController
    static class TestController {

        @GetMapping("/actuator/health")
        String health() {
            return "UP";
        }

        @GetMapping("/api/v1/public/ping")
        String publicPing() {
            return "pong";
        }

        @GetMapping("/api/v1/protected/me")
        String protectedMe(@AuthenticationPrincipal CurrentUser user) {
            return user.userId() + ":" + user.role() + ":" + user.region() + ":" + user.orgIdOptional().orElse("none");
        }

        @GetMapping("/api/v1/admin/users")
        String adminUsers() {
            return "admin-ok";
        }

        @GetMapping("/admin/rules")
        String adminRules() {
            return "admin-rules-ok";
        }

        @GetMapping("/api/v1/special")
        String special() {
            return "special-ok";
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableWebSecurity
    static class InvalidWildcardApplication extends SecurityConfigBase {
        @Override
        protected String[] publicEndpoints() {
            return new String[]{"/api/v1/**"};
        }

        @Bean
        SecurityFilterChain invalidChain(HttpSecurity http) throws Exception {
            return buildSecurityFilterChain(http, new GatewayHeaderFilter(defaultAuthenticationEntryPoint()));
        }
    }
}

