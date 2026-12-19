package studio.sunnyart.support;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/** The SQS emulator with the same queue file as docker compose (D-13). */
public final class ElasticMqTestContainer {

    @SuppressWarnings("resource") // lives for the whole test run; removed by Testcontainers
    public static final GenericContainer<?> ELASTICMQ =
            new GenericContainer<>(DockerImageName.parse("softwaremill/elasticmq-native:1.7.1"))
                    .withExposedPorts(9324)
                    .withCopyFileToContainer(MountableFile.forHostPath("../scripts/local/elasticmq.conf", 0644),
                            "/opt/elasticmq.conf")
                    .waitingFor(Wait.forListeningPort());

    static {
        ELASTICMQ.start();
    }

    private ElasticMqTestContainer() {
    }

    public static String endpoint() {
        return "http://" + ELASTICMQ.getHost() + ":" + ELASTICMQ.getMappedPort(9324);
    }
}
