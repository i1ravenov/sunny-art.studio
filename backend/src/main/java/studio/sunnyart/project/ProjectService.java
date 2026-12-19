package studio.sunnyart.project;

import java.time.Clock;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studio.sunnyart.common.InvalidRequestException;
import studio.sunnyart.common.ResourceNotFoundException;

@Service
public class ProjectService {

    private static final String RESOURCE = "Project";

    private final ProjectRepository projects;
    private final Clock clock;

    ProjectService(ProjectRepository projects, Clock clock) {
        this.projects = projects;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<Project> list(UUID ownerId, int page, int size) {
        return projects.findByOwnerIdOrderByUpdatedAtDescIdDesc(ownerId, PageRequest.of(page, size));
    }

    @Transactional(readOnly = true)
    public Project get(UUID ownerId, UUID projectId) {
        return projects.findByIdAndOwnerId(projectId, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE));
    }

    @Transactional
    public Project create(UUID ownerId, String title, String description) {
        return projects.save(new Project(ownerId, normalizeTitle(title), normalizeDescription(description),
                clock.instant()));
    }

    /** Applies a partial update: a {@code null} field is left unchanged; an empty description clears it. */
    @Transactional
    public Project update(UUID ownerId, UUID projectId, String title, String description) {
        Project project = get(ownerId, projectId);
        String newTitle = title == null ? project.getTitle() : normalizeTitle(title);
        String newDescription = description == null ? project.getDescription() : normalizeDescription(description);
        project.update(newTitle, newDescription, clock.instant());
        return project;
    }

    /**
     * Deletes the project. Research rows that reference it are removed by the database
     * in the same transaction ({@code ON DELETE CASCADE}, ADR-004 rule 6).
     */
    @Transactional
    public void delete(UUID ownerId, UUID projectId) {
        if (projects.deleteByIdAndOwnerId(projectId, ownerId) == 0) {
            throw new ResourceNotFoundException(RESOURCE);
        }
    }

    private static String normalizeTitle(String title) {
        String trimmed = title.strip();
        if (trimmed.isEmpty()) {
            throw new InvalidRequestException("title", "must not be blank");
        }
        return trimmed;
    }

    private static String normalizeDescription(String description) {
        if (description == null) {
            return null;
        }
        String trimmed = description.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
