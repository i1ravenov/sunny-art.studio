package studio.sunnyart.security;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/** Imports the production security configuration into web slice tests (without dev login). */
@TestConfiguration(proxyBeanMethods = false)
@Import({SecurityConfig.class, WebConfig.class, CurrentUserArgumentResolver.class})
public class SecurityTestConfig {
}
