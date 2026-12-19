package studio.sunnyart.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import studio.sunnyart.support.PostgresTestContainer;

/**
 * The browser's view over real HTTP (SEC-01): the CSRF cookie, login with the cookie
 * value in the X-XSRF-TOKEN header, session cookie flags, a state-changing request and logout.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class BrowserSessionIT {

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    private final Map<String, String> cookies = new LinkedHashMap<>();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
    }

    @Test
    void fullBrowserSession() throws Exception {
        HttpResponse<String> csrf = send("GET", "/api/v1/auth/csrf", null, null);
        assertThat(csrf.statusCode()).isEqualTo(204);
        String xsrfCookie = setCookie(csrf, "XSRF-TOKEN").orElseThrow();
        assertThat(xsrfCookie).doesNotContainIgnoringCase("HttpOnly"); // the SPA must read it

        HttpResponse<String> noToken = send("POST", "/api/v1/auth/login",
                "application/x-www-form-urlencoded", form("alice", "test-password"), false);
        assertThat(noToken.statusCode()).isEqualTo(403);

        HttpResponse<String> login = send("POST", "/api/v1/auth/login",
                "application/x-www-form-urlencoded", form("alice", "test-password"));
        assertThat(login.statusCode()).isEqualTo(204);
        String session = setCookie(login, "JSESSIONID").orElseThrow();
        assertThat(session).containsIgnoringCase("HttpOnly").containsIgnoringCase("SameSite=Lax");
        assertThat(setCookie(login, "XSRF-TOKEN")).as("token rotated for the new session").isPresent();

        assertThat(send("GET", "/api/v1/me", null, null).body()).contains("Alice (test)");

        HttpResponse<String> created = send("POST", "/api/v1/projects", "application/json", "{\"title\":\"Browser\"}");
        assertThat(created.statusCode()).isEqualTo(201);

        assertThat(send("POST", "/api/v1/auth/logout", null, null).statusCode()).isEqualTo(204);
        assertThat(send("GET", "/api/v1/me", null, null).statusCode()).isEqualTo(401);
    }

    private static String form(String username, String password) {
        return "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
    }

    private HttpResponse<String> send(String method, String path, String contentType, String body) throws Exception {
        return send(method, path, contentType, body, true);
    }

    /** Sends a request like the SPA does: cookies, and the XSRF-TOKEN cookie value as a header on writes. */
    private HttpResponse<String> send(String method, String path, String contentType, String body, boolean withToken)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        if (!cookies.isEmpty()) {
            request.header("Cookie", String.join("; ", cookies.entrySet().stream()
                    .map(e -> e.getKey() + "=" + e.getValue()).toList()));
        }
        if (withToken && !method.equals("GET") && cookies.containsKey("XSRF-TOKEN")) {
            request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
        }
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        for (String header : response.headers().allValues("Set-Cookie")) {
            String pair = header.split(";", 2)[0];
            String name = pair.substring(0, pair.indexOf('='));
            String value = pair.substring(pair.indexOf('=') + 1);
            if (value.isEmpty()) {
                cookies.remove(name);
            } else {
                cookies.put(name, value);
            }
        }
        return response;
    }

    private static Optional<String> setCookie(HttpResponse<String> response, String name) {
        List<String> headers = response.headers().allValues("Set-Cookie");
        return headers.stream().filter(h -> h.startsWith(name + "=") && !h.startsWith(name + "=;")).findFirst();
    }
}
