package studio.sunnyart.security;

import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import studio.sunnyart.user.AppUser;
import studio.sunnyart.user.AppUserRepository;

/**
 * Resolves {@link CurrentUser} from the security context. The identity's external
 * subject is looked up in {@code app_user}; an unknown or disabled user is rejected
 * with 401, so a deleted or disabled account loses access on its next request.
 */
@Component
class CurrentUserArgumentResolver implements HandlerMethodArgumentResolver {

    private final AppUserRepository users;

    CurrentUserArgumentResolver(AppUserRepository users) {
        this.users = users;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType().equals(CurrentUser.class);
    }

    @Override
    public CurrentUser resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        AppUser user = users.findByExternalSubject(externalSubject(authentication))
                .filter(AppUser::isActive)
                .orElseThrow(() -> new InsufficientAuthenticationException("Unknown or disabled user"));
        return new CurrentUser(user.getId(), user.getDisplayName(), user.getEmail());
    }

    /** Maps an authentication to the {@code app_user.external_subject} key. OIDC is added in Phase 8. */
    static String externalSubject(Authentication authentication) {
        if (authentication instanceof UsernamePasswordAuthenticationToken token && token.isAuthenticated()) {
            return DevAuthProperties.SUBJECT_PREFIX + token.getName();
        }
        throw new InsufficientAuthenticationException("Not authenticated");
    }
}
