package studio.sunnyart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import studio.sunnyart.support.IntegrationTest;

/**
 * OpenAPI drift check: the API description generated from the code must equal the
 * committed {@code contracts/openapi/backend-api.json}, from which the frontend types are
 * generated. After an intended API change, regenerate it with
 * {@code mvn verify -Dit.test=OpenApiContractIT -Dopenapi.update=true}.
 */
class OpenApiContractIT extends IntegrationTest {

    private static final Path CONTRACT = Path.of("..", "contracts", "openapi", "backend-api.json");

    @Test
    void committedContractMatchesTheCode() throws Exception {
        String generated = mvc.perform(get("/v3/api-docs")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8).strip() + "\n";

        if (Boolean.getBoolean("openapi.update")) {
            Files.createDirectories(CONTRACT.getParent());
            Files.writeString(CONTRACT, generated, StandardCharsets.UTF_8);
        }
        assertThat(CONTRACT).as("contracts/openapi/backend-api.json is missing; run with -Dopenapi.update=true")
                .exists();
        assertThat(Files.readString(CONTRACT, StandardCharsets.UTF_8))
                .as("The API changed; regenerate contracts/openapi/backend-api.json with -Dopenapi.update=true")
                .isEqualTo(generated);
    }
}
