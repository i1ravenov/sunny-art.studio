package studio.sunnyart.security;

import java.util.UUID;

/**
 * The authenticated, active user of the current request. Declare it as a controller
 * method parameter; it is resolved by {@link CurrentUserArgumentResolver}.
 */
public record CurrentUser(UUID id, String displayName, String email) {
}
