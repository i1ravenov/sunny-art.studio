package studio.sunnyart.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.userdetails.UserDetailsService;
import studio.sunnyart.user.UserProvisioningService;

/** SEC-03: dev login exists only when enabled, and never together with the aws profile. */
class DevAuthGuardTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfig.class, LocalDevAuthConfig.class)
            .withBean(UserProvisioningService.class, () -> org.mockito.Mockito.mock(UserProvisioningService.class))
            .withPropertyValues(
                    "sunny.auth.dev.password=secret",
                    "sunny.auth.dev.users[0].username=alice",
                    "sunny.auth.dev.users[0].display-name=Alice",
                    "sunny.auth.dev.users[0].email=alice@example.com");

    @Test
    void devLoginIsAbsentUnlessEnabled() {
        runner.run(context -> assertThat(context).doesNotHaveBean(UserDetailsService.class));
    }

    @Test
    void devLoginStartsWhenEnabledLocally() {
        runner.withPropertyValues("sunny.auth.dev.enabled=true", "spring.profiles.active=local")
                .run(context -> assertThat(context).hasSingleBean(UserDetailsService.class));
    }

    @Test
    void startupFailsWhenDevLoginIsCombinedWithAws() {
        runner.withPropertyValues("sunny.auth.dev.enabled=true", "spring.profiles.active=local,aws")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .rootCause().hasMessageContaining("aws profile"));
    }

    @Test
    void startupFailsWithoutAPassword() {
        runner.withPropertyValues("sunny.auth.dev.enabled=true", "sunny.auth.dev.password=")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .rootCause().hasMessageContaining("DEV_USER_PASSWORD"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(DevAuthProperties.class)
    static class PropertiesConfig {
    }
}
