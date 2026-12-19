package studio.sunnyart.security;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    @Operation(summary = "Issue the XSRF-TOKEN cookie",
            description = "Sets the XSRF-TOKEN cookie. Send its value in the X-XSRF-TOKEN header "
                    + "on every POST, PATCH, PUT and DELETE request, including login and logout.")
    @GetMapping("/csrf")
    ResponseEntity<Void> csrf(CsrfToken token) {
        token.getToken(); // loading the deferred token writes the cookie
        return ResponseEntity.noContent().build();
    }
}
