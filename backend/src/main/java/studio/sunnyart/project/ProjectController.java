package studio.sunnyart.project;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import studio.sunnyart.common.PageResponse;
import studio.sunnyart.project.ProjectDtos.CreateProjectRequest;
import studio.sunnyart.project.ProjectDtos.ProjectResponse;
import studio.sunnyart.project.ProjectDtos.UpdateProjectRequest;
import studio.sunnyart.security.CurrentUser;

@RestController
@RequestMapping("/api/v1/projects")
class ProjectController {

    private final ProjectService service;

    ProjectController(ProjectService service) {
        this.service = service;
    }

    @GetMapping
    PageResponse<ProjectResponse> list(CurrentUser user,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return PageResponse.of(service.list(user.id(), page, size), ProjectResponse::from);
    }

    @PostMapping
    ResponseEntity<ProjectResponse> create(CurrentUser user, @Valid @RequestBody CreateProjectRequest request) {
        Project project = service.create(user.id(), request.title(), request.description());
        return ResponseEntity.created(URI.create("/api/v1/projects/" + project.getId()))
                .body(ProjectResponse.from(project));
    }

    @GetMapping("/{projectId}")
    ProjectResponse get(CurrentUser user, @PathVariable UUID projectId) {
        return ProjectResponse.from(service.get(user.id(), projectId));
    }

    @PatchMapping("/{projectId}")
    ProjectResponse update(CurrentUser user, @PathVariable UUID projectId,
            @Valid @RequestBody UpdateProjectRequest request) {
        return ProjectResponse.from(service.update(user.id(), projectId, request.title(), request.description()));
    }

    @DeleteMapping("/{projectId}")
    ResponseEntity<Void> delete(CurrentUser user, @PathVariable UUID projectId) {
        service.delete(user.id(), projectId);
        return ResponseEntity.noContent().build();
    }
}
