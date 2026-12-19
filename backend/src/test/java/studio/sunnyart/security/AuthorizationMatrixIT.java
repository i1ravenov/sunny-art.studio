package studio.sunnyart.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import studio.sunnyart.support.IntegrationTest;

/**
 * SEC-01 and SEC-02 for every endpoint: unauthenticated requests get 401, another user's
 * resources look missing (404), and state-changing requests without a CSRF token get 403.
 * The inventory test fails when an endpoint is added without a row here (plan §10.4).
 */
class AuthorizationMatrixIT extends IntegrationTest {

    /** One row per endpoint. {@code ownerScoped} rows use another user's project id. */
    record Endpoint(HttpMethod method, String pattern, boolean ownerScoped, String body) {

        String key() {
            return method.name() + " " + pattern;
        }

        boolean mutating() {
            return method != HttpMethod.GET;
        }
    }

    static final List<Endpoint> ENDPOINTS = List.of(
            new Endpoint(HttpMethod.GET, "/api/v1/me", false, null),
            new Endpoint(HttpMethod.GET, "/api/v1/projects", false, null),
            new Endpoint(HttpMethod.POST, "/api/v1/projects", false, "{\"title\":\"T\"}"),
            new Endpoint(HttpMethod.GET, "/api/v1/projects/{projectId}", true, null),
            new Endpoint(HttpMethod.PATCH, "/api/v1/projects/{projectId}", true, "{\"title\":\"T\"}"),
            new Endpoint(HttpMethod.DELETE, "/api/v1/projects/{projectId}", true, null),
            new Endpoint(HttpMethod.GET, "/api/v1/projects/{projectId}/questions", true, null),
            new Endpoint(HttpMethod.GET, "/api/v1/projects/{projectId}/research", true, null),
            new Endpoint(HttpMethod.POST, "/api/v1/projects/{projectId}/research", true, "{\"question\":\"Q\"}"),
            new Endpoint(HttpMethod.GET, "/api/v1/research/{researchId}", true, null),
            new Endpoint(HttpMethod.GET, "/api/v1/research/{researchId}/status", true, null),
            new Endpoint(HttpMethod.GET, "/api/v1/research/{researchId}/events", true, null),
            new Endpoint(HttpMethod.POST, "/api/v1/research/{researchId}/cancel", true, null));

    /** Endpoints that are public by design, with the reason. */
    static final Set<String> PUBLIC = Set.of(
            "GET /api/v1/auth/csrf"); // issues the CSRF cookie needed for login

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    TestUser owner;
    TestUser other;
    String ownersProjectId;
    String ownersResearchId;

    @BeforeEach
    void ownerWithProject() throws Exception {
        owner = newUser();
        other = newUser();
        String body = mvc.perform(request(HttpMethod.POST, "/api/v1/projects").with(owner.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Owner's\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        ownersProjectId = JsonPath.read(body, "$.id");
        String started = mvc.perform(request(HttpMethod.POST, "/api/v1/projects/" + ownersProjectId + "/research")
                        .with(owner.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"Q\"}"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        ownersResearchId = JsonPath.read(started, "$.researchId");
    }

    static Stream<Endpoint> endpoints() {
        return ENDPOINTS.stream();
    }

    static Stream<Endpoint> ownerScoped() {
        return ENDPOINTS.stream().filter(Endpoint::ownerScoped);
    }

    static Stream<Endpoint> mutating() {
        return ENDPOINTS.stream().filter(Endpoint::mutating);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("endpoints")
    void unauthenticatedGets401(Endpoint endpoint) throws Exception {
        mvc.perform(build(endpoint).with(csrf())).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("ownerScoped")
    void anotherUserGets404(Endpoint endpoint) throws Exception {
        mvc.perform(build(endpoint).with(other.auth()).with(csrf())).andExpect(status().isNotFound());
        // and the owner's project is untouched
        mvc.perform(request(HttpMethod.GET, "/api/v1/projects/" + ownersProjectId).with(owner.auth()))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.title").value("Owner's"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("mutating")
    void missingCsrfTokenGets403(Endpoint endpoint) throws Exception {
        mvc.perform(build(endpoint).with(owner.auth())).andExpect(status().isForbidden());
    }

    @Test
    void everyEndpointIsInTheMatrix() {
        Set<String> mapped = new TreeSet<>();
        for (RequestMappingInfo info : handlerMapping.getHandlerMethods().keySet()) {
            for (String pattern : info.getPatternValues()) {
                if (!pattern.startsWith("/api/")) {
                    continue; // actuator and springdoc are covered by their own tests
                }
                info.getMethodsCondition().getMethods()
                        .forEach(method -> mapped.add(method.name() + " " + pattern));
            }
        }
        Set<String> covered = new TreeSet<>(PUBLIC);
        ENDPOINTS.forEach(endpoint -> covered.add(endpoint.key()));
        assertThat(mapped)
                .as("Every API endpoint needs a row in AuthorizationMatrixIT.ENDPOINTS (or PUBLIC)")
                .isEqualTo(covered);
    }

    private MockHttpServletRequestBuilder build(Endpoint endpoint) {
        String uri = endpoint.pattern().replace("{projectId}", ownersProjectId)
                .replace("{researchId}", ownersResearchId);
        MockHttpServletRequestBuilder builder = request(endpoint.method(), uri);
        if (endpoint.body() != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(endpoint.body());
        }
        return builder;
    }
}
