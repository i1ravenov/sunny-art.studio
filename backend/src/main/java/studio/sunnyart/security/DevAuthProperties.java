package studio.sunnyart.security;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local development login (D-07): seeded users with one shared password taken from the
 * environment. Enabled only by {@code sunny.auth.dev.enabled=true}, which the {@code local}
 * profile sets; it can never start together with the {@code aws} profile (SEC-03).
 */
@ConfigurationProperties("sunny.auth.dev")
public record DevAuthProperties(boolean enabled, String password, List<DevUser> users) {

    /** Prefix of {@code app_user.external_subject} for dev users. */
    public static final String SUBJECT_PREFIX = "dev:";

    public DevAuthProperties {
        users = users == null ? List.of() : List.copyOf(users);
    }

    public record DevUser(String username, String displayName, String email) {
    }
}
