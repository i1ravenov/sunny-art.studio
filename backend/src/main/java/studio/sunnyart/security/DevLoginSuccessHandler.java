package studio.sunnyart.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.csrf.CsrfToken;
import studio.sunnyart.user.UserProvisioningService;

/**
 * After a successful dev login: provision the {@code app_user} row, issue a fresh CSRF
 * cookie for the new session, and answer 204 instead of redirecting (the client is a SPA).
 */
class DevLoginSuccessHandler implements AuthenticationSuccessHandler {

    private final UserProvisioningService provisioning;
    private final Map<String, DevAuthProperties.DevUser> users;

    DevLoginSuccessHandler(UserProvisioningService provisioning, Map<String, DevAuthProperties.DevUser> users) {
        this.provisioning = provisioning;
        this.users = users;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) {
        DevAuthProperties.DevUser user = users.get(authentication.getName());
        provisioning.provision(DevAuthProperties.SUBJECT_PREFIX + user.username(), user.email(), user.displayName());
        if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
            token.getToken(); // loading the deferred token writes the new XSRF-TOKEN cookie
        }
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    }
}
