package studio.sunnyart.messaging;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("sunny.sqs")
public record SqsProperties(String endpoint, String region, String researchQueue) {

    boolean emulated() {
        return endpoint != null && !endpoint.isBlank();
    }
}
