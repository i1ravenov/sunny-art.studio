package studio.sunnyart.project;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import studio.sunnyart.support.IntegrationTest;

class ProjectApiIT extends IntegrationTest {

    @Test
    void createReadUpdateDelete() throws Exception {
        TestUser alice = newUser();

        String created = mvc.perform(post("/api/v1/projects").with(alice.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"  Quantum batteries  \",\"description\":\"Survey\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/api/v1/projects/")))
                .andExpect(jsonPath("$.title").value("Quantum batteries"))
                .andExpect(jsonPath("$.description").value("Survey"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");

        mvc.perform(get("/api/v1/projects/{id}", id).with(alice.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.title").value("Quantum batteries"));

        mvc.perform(patch("/api/v1/projects/{id}", id).with(alice.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Solid-state batteries\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Solid-state batteries"))
                .andExpect(jsonPath("$.description").value("Survey"));

        mvc.perform(patch("/api/v1/projects/{id}", id).with(alice.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").doesNotExist());

        mvc.perform(delete("/api/v1/projects/{id}", id).with(alice.auth()).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/projects/{id}", id).with(alice.auth()))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/projects/{id}", id).with(alice.auth()).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void listShowsOnlyOwnProjectsNewestFirstAndPaginates() throws Exception {
        TestUser alice = newUser();
        TestUser bob = newUser();
        for (String title : new String[] {"First", "Second", "Third"}) {
            create(alice, title);
        }
        create(bob, "Bob's project");

        mvc.perform(get("/api/v1/projects").param("size", "2").with(alice.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].title").value("Third"))
                .andExpect(jsonPath("$.items[1].title").value("Second"));

        mvc.perform(get("/api/v1/projects").param("page", "1").param("size", "2").with(alice.auth()))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].title").value("First"));
    }

    @Test
    void omitsAnEmptyDescriptionInsteadOfSendingNull() throws Exception {
        TestUser alice = newUser();
        String id = create(alice, "Untitled study");
        mvc.perform(get("/api/v1/projects/{id}", id).with(alice.auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").doesNotHaveJsonPath()); // absent, not null
    }

    @Test
    void emptyListForNewUser() throws Exception {
        mvc.perform(get("/api/v1/projects").with(newUser().auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void patchRejectsBlankTitle() throws Exception {
        TestUser alice = newUser();
        String id = create(alice, "Title");
        mvc.perform(patch("/api/v1/projects/{id}", id).with(alice.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("title"));
    }

    private String create(TestUser user, String title) throws Exception {
        String body = mvc.perform(post("/api/v1/projects").with(user.auth()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }
}
