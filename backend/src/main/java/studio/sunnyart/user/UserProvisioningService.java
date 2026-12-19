package studio.sunnyart.user;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studio.sunnyart.common.Ids;

/**
 * Creates or refreshes the {@code app_user} row for an identity at login. The same path
 * serves dev login now and the Cognito login later (D-07): the identity provider's
 * subject is the stable key.
 */
@Service
public class UserProvisioningService {

    private final JdbcClient jdbc;
    private final Clock clock;

    public UserProvisioningService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Inserts the user if new, otherwise updates profile fields and last-seen time; returns the user id. */
    @Transactional
    public UUID provision(String externalSubject, String email, String displayName) {
        Timestamp now = Timestamp.from(clock.instant());
        return jdbc.sql("""
                INSERT INTO app.app_user (id, external_subject, email, display_name, created_at, last_seen_at)
                VALUES (:id, :subject, :email, :displayName, :now, :now)
                ON CONFLICT (external_subject) DO UPDATE
                    SET email = EXCLUDED.email,
                        display_name = EXCLUDED.display_name,
                        last_seen_at = EXCLUDED.last_seen_at
                RETURNING id
                """)
                .param("id", Ids.newId())
                .param("subject", externalSubject)
                .param("email", email)
                .param("displayName", displayName)
                .param("now", now)
                .query(UUID.class)
                .single();
    }
}
