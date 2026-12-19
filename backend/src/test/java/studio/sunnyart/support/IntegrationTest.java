package studio.sunnyart.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import studio.sunnyart.user.UserProvisioningService;

/** Base class for tests against the full application and a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTest {

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected UserProvisioningService provisioning;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        PostgresTestContainer.register(registry);
    }

    /** Creates a fresh user (unique per call, so tests don't share data) and returns a request authenticated as them. */
    protected TestUser newUser() {
        String name = "user-" + UUID.randomUUID();
        UUID id = provisioning.provision("dev:" + name, name + "@example.com", name);
        return new TestUser(id, name);
    }

    public record TestUser(UUID id, String username) {

        public RequestPostProcessor auth() {
            return user(username).roles("USER");
        }
    }
}
