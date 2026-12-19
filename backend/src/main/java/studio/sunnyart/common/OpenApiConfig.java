package studio.sunnyart.common;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.security.web.csrf.CsrfToken;
import studio.sunnyart.security.CurrentUser;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI description exported to {@code contracts/openapi/backend-api.json} (checked for
 * drift by {@code OpenApiContractIT}). Login and logout are handled by Spring Security
 * filters, which springdoc cannot see, so they are added here by hand.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

    private static final String SESSION = "session";

    static {
        // Injected by the server, not sent by clients.
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(CurrentUser.class, CsrfToken.class);
    }

    @Bean
    OpenAPI sunnyArtOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Sunny Art backend API").version("v1"))
                .servers(List.of(new Server().url("/")))
                .components(new Components().addSecuritySchemes(SESSION, new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.COOKIE).name("JSESSIONID")
                        .description("Session cookie. State-changing requests also need the X-XSRF-TOKEN header.")))
                .addSecurityItem(new SecurityRequirement().addList(SESSION));
    }

    @Bean
    OpenApiCustomizer authEndpoints() {
        return openApi -> {
            ObjectSchema loginForm = new ObjectSchema();
            loginForm.addProperty("username", new StringSchema());
            loginForm.addProperty("password", new StringSchema());
            loginForm.setRequired(List.of("username", "password"));
            ApiResponses loginResponses = new ApiResponses()
                    .addApiResponse("204", new ApiResponse().description("Logged in; the session cookie is set"))
                    .addApiResponse("401", new ApiResponse().description("Invalid username or password"))
                    .addApiResponse("403", new ApiResponse().description("Missing or invalid CSRF token"));
            openApi.path("/api/v1/auth/login", new PathItem().post(new Operation()
                    .operationId("login").addTagsItem("auth-controller")
                    .summary("Dev login (local profile only)")
                    .security(List.of())
                    .requestBody(new RequestBody().required(true).content(new Content()
                            .addMediaType("application/x-www-form-urlencoded", new MediaType().schema(loginForm))))
                    .responses(loginResponses)));
            openApi.path("/api/v1/auth/logout", new PathItem().post(new Operation()
                    .operationId("logout").addTagsItem("auth-controller")
                    .summary("End the session")
                    .responses(new ApiResponses()
                            .addApiResponse("204", new ApiResponse().description("Logged out"))
                            .addApiResponse("403", new ApiResponse().description("Missing or invalid CSRF token")))));
        };
    }
}
