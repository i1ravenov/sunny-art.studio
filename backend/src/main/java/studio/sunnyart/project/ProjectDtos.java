package studio.sunnyart.project;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

final class ProjectDtos {

    private ProjectDtos() {
    }

    record CreateProjectRequest(
            @NotBlank @Size(max = Project.TITLE_MAX) String title,
            @Size(max = Project.DESCRIPTION_MAX) String description) {
    }

    /** Partial update: omitted or {@code null} fields stay unchanged; {@code ""} clears the description. */
    record UpdateProjectRequest(
            @Size(min = 1, max = Project.TITLE_MAX) String title,
            @Size(max = Project.DESCRIPTION_MAX) String description) {
    }

    record ProjectResponse(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title, String description,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant updatedAt) {

        static ProjectResponse from(Project project) {
            return new ProjectResponse(project.getId(), project.getTitle(), project.getDescription(),
                    project.getCreatedAt(), project.getUpdatedAt());
        }
    }
}
