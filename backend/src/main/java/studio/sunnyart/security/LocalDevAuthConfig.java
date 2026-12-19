package studio.sunnyart.security;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import studio.sunnyart.user.UserProvisioningService;

/** Dev login beans. Fails fast when combined with the {@code aws} profile (SEC-03). */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("sunny.auth.dev.enabled")
class LocalDevAuthConfig {

    private final DevAuthProperties properties;

    LocalDevAuthConfig(DevAuthProperties properties, Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("aws"))) {
            throw new IllegalStateException(
                    "Dev login (sunny.auth.dev.enabled) must never run with the aws profile (SEC-03)");
        }
        if (properties.password() == null || properties.password().isBlank()) {
            throw new IllegalStateException("sunny.auth.dev.password is not set (DEV_USER_PASSWORD)");
        }
        if (properties.users().isEmpty()) {
            throw new IllegalStateException("sunny.auth.dev.users is empty");
        }
        this.properties = properties;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService devUserDetailsService(PasswordEncoder encoder) {
        String encoded = encoder.encode(properties.password());
        return new InMemoryUserDetailsManager(properties.users().stream()
                .map(user -> User.withUsername(user.username()).password(encoded).roles("USER").build())
                .toList());
    }

    @Bean
    DevLoginSuccessHandler devLoginSuccessHandler(UserProvisioningService provisioning) {
        Map<String, DevAuthProperties.DevUser> byName = properties.users().stream()
                .collect(Collectors.toUnmodifiableMap(DevAuthProperties.DevUser::username, Function.identity()));
        return new DevLoginSuccessHandler(provisioning, byName);
    }
}
