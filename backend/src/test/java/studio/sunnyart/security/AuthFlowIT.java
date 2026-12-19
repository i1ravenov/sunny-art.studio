package studio.sunnyart.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import studio.sunnyart.support.IntegrationTest;
import studio.sunnyart.user.AppUserRepository;

/**
 * Dev-login flow through MockMvc: form login, provisioning, session, logout (SEC-01).
 * Cookie behavior is tested over real HTTP in {@link BrowserSessionIT}, because the
 * {@code csrf()} test helper replaces the CSRF token store on the shared filter.
 */
class AuthFlowIT extends IntegrationTest {

    @Autowired
    AppUserRepository users;

    @Test
    void loginProvisionsTheUserAndOpensASession() throws Exception {
        MvcResult login = mvc.perform(post("/api/v1/auth/login").with(csrf())
                        .param("username", "alice").param("password", "test-password"))
                .andExpect(status().isNoContent())
                .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        assertThat(session).isNotNull();
        assertThat(users.findByExternalSubject("dev:alice")).isPresent();

        mvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Alice (test)"))
                .andExpect(jsonPath("$.email").value("alice@example.com"));

        mvc.perform(post("/api/v1/auth/logout").session(session).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/me").session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongPasswordGets401Problem() throws Exception {
        mvc.perform(post("/api/v1/auth/login").with(csrf())
                        .param("username", "alice").param("password", "wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid username or password."));
    }

    @Test
    void loginWithoutCsrfTokenIsRejected() throws Exception {
        mvc.perform(post("/api/v1/auth/login").param("username", "alice").param("password", "test-password"))
                .andExpect(status().isForbidden());
    }
}
