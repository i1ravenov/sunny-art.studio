package studio.sunnyart.project;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import studio.sunnyart.security.SecurityTestConfig;
import studio.sunnyart.user.AppUser;
import studio.sunnyart.user.AppUserRepository;

/** Web slice: request validation, Problem Details and the security filter chain, without a database. */
@WebMvcTest(ProjectController.class)
@Import(SecurityTestConfig.class)
class ProjectControllerWebTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ProjectService service;

    @MockitoBean
    AppUserRepository users;

    @BeforeEach
    void knownUser() {
        AppUser alice = org.mockito.Mockito.mock(AppUser.class);
        when(alice.getId()).thenReturn(UUID.randomUUID());
        when(alice.isActive()).thenReturn(true);
        when(users.findByExternalSubject("dev:alice")).thenReturn(Optional.of(alice));
    }

    @Test
    void rejectsBlankTitleWithProblemDetails() throws Exception {
        mvc.perform(post("/api/v1/projects").with(user("alice")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors[0].field").value("title"));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsTitleOver200Characters() throws Exception {
        String body = "{\"title\":\"" + "x".repeat(201) + "\"}";
        mvc.perform(post("/api/v1/projects").with(user("alice")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("title"));
    }

    @Test
    void rejectsPageSizeOver100() throws Exception {
        mvc.perform(get("/api/v1/projects").param("size", "101").with(user("alice")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void rejectsMalformedProjectId() throws Exception {
        mvc.perform(get("/api/v1/projects/not-a-uuid").with(user("alice")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returns401ProblemWhenNotLoggedIn() throws Exception {
        mvc.perform(get("/api/v1/projects"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void returns403ProblemWithoutCsrfToken() throws Exception {
        mvc.perform(post("/api/v1/projects").with(user("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"A\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Missing or invalid CSRF token."));
        verifyNoInteractions(service);
    }

    @Test
    void returns401ForAnAuthenticatedButUnknownUser() throws Exception {
        mvc.perform(get("/api/v1/projects").with(user("mallory")))
                .andExpect(status().isUnauthorized());
    }
}
