package studio.sunnyart.user;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import studio.sunnyart.security.CurrentUser;

@RestController
@RequestMapping("/api/v1/me")
class MeController {

    @GetMapping
    MeResponse me(CurrentUser user) {
        return new MeResponse(user.id(), user.displayName(), user.email());
    }
}
