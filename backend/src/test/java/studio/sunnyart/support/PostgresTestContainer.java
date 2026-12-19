package studio.sunnyart.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * One PostgreSQL container (pgvector image, as in docker compose) for the whole test run.
 * The same role script as local development creates sunny_migrator, sunny_backend and
 * sunny_ai; Flyway then runs as sunny_migrator and the application as sunny_backend.
 */
public final class PostgresTestContainer {

    public static final String DATABASE = "sunny_art";
    public static final String ADMIN_PASSWORD = "admin-test";        // test-only values
    public static final String MIGRATOR_PASSWORD = "migrator-test";
    public static final String BACKEND_PASSWORD = "backend-test";
    public static final String AI_PASSWORD = "ai-test";

    public static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"))
            .withDatabaseName(DATABASE)
            .withUsername("sunny_admin")
            .withPassword(ADMIN_PASSWORD)
            .withEnv("SUNNY_DB_MIGRATOR_PASSWORD", MIGRATOR_PASSWORD)
            .withEnv("SUNNY_DB_BACKEND_PASSWORD", BACKEND_PASSWORD)
            .withEnv("SUNNY_DB_AI_PASSWORD", AI_PASSWORD)
            .withCopyFileToContainer(MountableFile.forHostPath("../scripts/local/db-init.sh", 0755),
                    "/docker-entrypoint-initdb.d/10-db-init.sh");

    static {
        POSTGRES.start();
    }

    private PostgresTestContainer() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "sunny_backend");
        registry.add("spring.datasource.password", () -> BACKEND_PASSWORD);
        registry.add("spring.flyway.user", () -> "sunny_migrator");
        registry.add("spring.flyway.password", () -> MIGRATOR_PASSWORD);
    }
}
