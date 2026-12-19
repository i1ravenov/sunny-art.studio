package studio.sunnyart.messaging;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SqsProperties.class)
class SqsConfig {

    @Bean
    SqsClient sqsClient(SqsProperties properties, Environment environment) {
        SqsClientBuilder builder = SqsClient.builder()
                .region(Region.of(properties.region()))
                .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(5)));
        if (properties.emulated()) {
            if (environment.acceptsProfiles(Profiles.of("aws"))) {
                throw new IllegalStateException("sunny.sqs.endpoint must not be set with the aws profile");
            }
            // Fixed dummy credentials: real AWS keys on the machine are never read or sent.
            builder.endpointOverride(URI.create(properties.endpoint()))
                    .credentialsProvider(StaticCredentialsProvider.create(
                            AwsBasicCredentials.create("local", "local")));
        }
        return builder.build();
    }
}
